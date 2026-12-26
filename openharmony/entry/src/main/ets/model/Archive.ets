import { webview } from '@kit.ArkWeb';
import { Article, Copy, Library, Link, stamp, validLink } from './Library';
import { GUIDE, LAKE, canRetain, isLocalPage, originOf } from './Address';
import { util } from '@kit.ArkTS';

export function collectionSite(address: string): string {
  return isLocalPage(address) ? '沿途' : originOf(address);
}

export function directoryOf(address: string): string {
  const path = address.split(/[?#]/)[0].split('/').slice(3, -1);
  return !path.length ? '/' : '/' + path.join('/') + '/';
}

function localLinks(address: string): Link[] {
  return address === GUIDE ? [{ title: '下一篇　林间泛舟 →', url: LAKE }] :
    [{ title: '← 上一篇　去看灯塔', url: GUIDE }];
}

export function decodeResult(value: string): string {
  if (value.startsWith('"')) {
    return JSON.parse(value) as string;
  }
  return value;
}

export async function extract(controller: webview.WebviewController, script: string, address: string): Promise<Article> {
  const value = decodeResult(await controller.runJavaScript(script));
  if (!value || value.length > 900000 || controller.getUrl() !== address) {
    throw new Error('no readable content');
  }
  const article = JSON.parse(value) as Article;
  if (article.url !== address || (!isLocalPage(address) && !canRetain(address)) ||
    typeof article.text !== 'string' || !article.text.trim() || typeof article.title !== 'string' ||
    !Array.isArray(article.links) || !Array.isArray(article.pictures)) {
    throw new Error('invalid article');
  }
  article.title = article.title.slice(0, 180) || address;
  article.text = article.text.slice(0, 160000);
  article.links = isLocalPage(address) ? localLinks(address) : article.links.slice(0, 40).filter((link: Link) => validLink(link) &&
    canRetain(link.url) && originOf(link.url) === originOf(address) && link.title.length <= 120);
  article.pictures = article.pictures.slice(0, 6).filter((s: string) => typeof s === 'string' &&
    s.length <= 500000 && /^data:image\/jpeg;base64,[a-zA-Z0-9+/=]+$/.test(s));
  return article;
}

export function validCopy(item: Copy): boolean {
  return !!item && typeof item.id === 'string' && /^\d+-\d+$/.test(item.id) &&
    typeof item.url === 'string' && (isLocalPage(item.url) || canRetain(item.url)) &&
    typeof item.title === 'string' && typeof item.folder === 'string' && typeof item.size === 'number' &&
    typeof item.offset === 'number' && typeof item.accessed === 'number' &&
    (item.revision === undefined || /^\d+-\d+$/.test(item.revision)) &&
    (item.packId === undefined || typeof item.packId === 'string');
}

export class Archive {
  items: Copy[] = [];
  private busy: boolean = false;

  async load(lib: Library): Promise<void> {
    const data = (JSON.parse(await lib.read('shelf') || '[]') as Copy[]);
    if (!Array.isArray(data) || !data.every(validCopy)) {
      throw new Error('invalid shelf');
    }
    const origins = new Map<string, string>();
    const ids = new Set<string>();
    for (const item of data) {
      if (item.packId === undefined) {
        item.packId = item.folder || '';
      }
      const site = collectionSite(item.url);
      if (ids.has(item.id) || (item.packId && origins.has(item.packId) && origins.get(item.packId) !== site)) {
        throw new Error('inconsistent shelf');
      }
      ids.add(item.id);
      if (item.packId) {
        origins.set(item.packId, site);
      }
    }
    this.items = data;
  }

  async save(lib: Library, article: Article, packId: string, folder: string, existingId: string = ''): Promise<Copy> {
    if (this.busy) {
      throw new Error('busy');
    }
    this.busy = true;
    try {
      const owner = this.items.find((entry: Copy) => entry.packId === packId);
      if (packId && owner && collectionSite(owner.url) !== collectionSite(article.url)) {
        throw new Error('wrong site');
      }
      const old = this.items.find((entry: Copy) => entry.url === article.url && entry.packId === packId &&
        (!existingId || entry.id === existingId));
      if (existingId && !old) {
        throw new Error('stale copy');
      }
      const data = JSON.stringify(article);
      const revision = stamp();
      const item: Copy = { id: old?.id || revision, revision: revision, packId: packId,
        title: article.title, url: article.url, folder: packId ? (owner?.folder || folder) : '',
        offset: old?.offset || 0, time: Date.now(), accessed: old?.accessed || 0,
        size: new util.TextEncoder().encodeInto(data).byteLength };
      const next = [item, ...this.items.filter((c: Copy) => c.id !== old?.id)];
      if (next.length > 200 || next.reduce((s: number, c: Copy) => s + c.size, 0) > 64 * 1024 * 1024) {
        throw new Error('limit');
      }
      await lib.write('article-' + revision, data);
      try {
        await lib.write('shelf', JSON.stringify(next));
      } catch {
        await lib.deleteArticle(revision).catch(() => {});
        throw new Error('index write failed');
      }
      this.items = next;
      if (old) {
        await lib.deleteArticle(old.revision || old.id).catch(() => {});
      }
      return item;
    } finally {
      this.busy = false;
    }
  }

  async read(lib: Library, item: Copy): Promise<Article> {
    const article = JSON.parse(await lib.read('article-' + (item.revision || item.id))) as Article;
    if (article.url !== item.url || !this.items.some((entry: Copy) => entry.id === item.id &&
      entry.revision === item.revision && entry.packId === item.packId) ||
      !Array.isArray(article.links) || !Array.isArray(article.pictures) || typeof article.text !== 'string' ||
      typeof article.title !== 'string' || !article.pictures.every((src: string) => typeof src === 'string' &&
        /^data:image\/jpeg;base64,[a-zA-Z0-9+/=]+$/.test(src) && src.length <= 500000)) {
      throw new Error('stale copy');
    }
    article.links = isLocalPage(item.url) ? localLinks(item.url) : article.links.filter((link: Link) =>
      validLink(link) && canRetain(link.url) && originOf(link.url) === originOf(item.url));
    return article;
  }

  async organize(lib: Library, packId: string, name: string, onlyId: string = ''): Promise<void> {
    if (!packId || this.busy) {
      throw new Error('invalid collection');
    }
    this.busy = true;
    try {
      const next = this.items.map((item: Copy): Copy => {
        if (item.packId !== packId || (onlyId && item.id !== onlyId)) {
          return item;
        }
        const updated: Copy = { id: item.id, revision: item.revision, title: item.title, url: item.url,
          offset: item.offset, size: item.size, time: item.time, accessed: item.accessed,
          packId: name ? packId : '', folder: name };
        return updated;
      });
      await lib.write('shelf', JSON.stringify(next));
      this.items = next;
    } finally {
      this.busy = false;
    }
  }

  async progress(lib: Library, id: string, offset: number): Promise<void> {
    if (this.busy || !this.items.some((c: Copy) => c.id === id)) {
      return;
    }
    const item = this.items.find((c: Copy) => c.id === id);
    if (item) {
      item.offset = Math.max(0, offset);
      item.accessed = Date.now();
      await lib.write('shelf', JSON.stringify(this.items));
    }
  }

  async remove(lib: Library, id: string): Promise<void> {
    if (this.busy) {
      throw new Error('busy');
    }
    this.busy = true;
    try {
      const old = this.items.find((entry: Copy) => entry.id === id);
      const next = this.items.filter((c: Copy) => c.id !== id);
      await lib.write('shelf', JSON.stringify(next));
      this.items = next;
      await lib.deleteArticle(old?.revision || id).catch(() => {});
    } finally {
      this.busy = false;
    }
  }
}

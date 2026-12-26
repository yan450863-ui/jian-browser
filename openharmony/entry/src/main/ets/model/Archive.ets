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

interface Position {
  id: string;
  packId: string;
  revision: string;
  offset: number;
  accessed: number;
}

function fileKey(item: Copy): string {
  return item.revision || item.id;
}

export class Archive {
  items: Copy[] = [];
  private busy: boolean = false;
  private changes: Map<string, Position> = new Map<string, Position>();

  private totalSize(entries: Copy[]): number {
    const sizes = new Map<string, number>();
    entries.forEach((copy: Copy) => sizes.set(fileKey(copy), copy.size));
    let total = 0;
    sizes.forEach((bytes: number) => { total += bytes; });
    return total;
  }

  private async releaseArticle(lib: Library, key: string): Promise<void> {
    if (!this.items.some((entry: Copy) => fileKey(entry) === key)) {
      await lib.deleteArticle(key).catch(() => {});
    }
  }

  async load(lib: Library): Promise<void> {
    const data = (JSON.parse(await lib.read('shelf') || '[]') as Copy[]);
    if (!Array.isArray(data) || !data.every(validCopy)) {
      throw new Error('invalid shelf');
    }
    const origins = new Map<string, string>();
    const ids = new Set<string>();
    const files = new Map<string, Copy>();
    for (const item of data) {
      if (item.packId === undefined) {
        item.packId = item.folder || '';
      }
      const site = collectionSite(item.url);
      if (ids.has(item.id) || (item.packId && origins.has(item.packId) && origins.get(item.packId) !== site)) {
        throw new Error('inconsistent shelf');
      }
      const file = files.get(fileKey(item));
      if (file && (file.url !== item.url || file.size !== item.size)) { throw new Error('file conflict'); }
      files.set(fileKey(item), item);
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
      const size = new util.TextEncoder().encodeInto(data).byteLength;
      const sameUrl = this.items.find((entry: Copy) => entry.url === article.url && entry.id !== old?.id);
      const candidate = old || sameUrl;
      let shared = '';
      if (candidate && candidate.size === size) {
        try {
          const key = fileKey(candidate);
          if (await lib.read('article-' + key) === data) { shared = key; }
        } catch { /* A new capture can replace a missing local body. */ }
      }
      const id = old?.id || stamp();
      const revision = shared || (old ? stamp() : id);
      const item: Copy = { id: id, revision: revision, packId: packId,
        title: article.title, url: article.url, folder: packId ? (owner?.folder || folder) : '',
        offset: old?.offset ?? (shared ? sameUrl?.offset || 0 : 0), time: Date.now(),
        accessed: old?.accessed || 0, size: size };
      const next = [item, ...this.items.filter((c: Copy) => c.id !== old?.id)];
      if (next.length > 200 || this.totalSize(next) > 64 * 1024 * 1024) {
        throw new Error('limit');
      }
      if (!shared) { await lib.write('article-' + revision, data); }
      try {
        await lib.write('shelf', JSON.stringify(next));
      } catch {
        if (!shared) { await lib.deleteArticle(revision).catch(() => {}); }
        throw new Error('index write failed');
      }
      this.items = next;
      if (old) { await this.releaseArticle(lib, fileKey(old)); }
      return item;
    } finally {
      this.busy = false;
      await this.flushPositions(lib).catch(() => {});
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
      await this.flushPositions(lib).catch(() => {});
    }
  }

  async progress(lib: Library, id: string, packId: string, revision: string, offset: number, opened: boolean): Promise<void> {
    const item = this.items.find((c: Copy) => c.id === id && c.packId === packId && fileKey(c) === revision);
    if (!item || !Number.isFinite(offset)) { return; }
    const value = Math.max(0, Math.round(offset));
    const last = this.changes.get(id);
    if (!opened && (last ? last.offset : item.offset) === value) { return; }
    this.changes.set(id, { id: id, packId: packId, revision: revision, offset: value, accessed: Date.now() });
    await this.flushPositions(lib);
  }

  private async flushPositions(lib: Library): Promise<void> {
    if (this.busy || !this.changes.size) { return; }
    let changed = false;
    this.changes.forEach((request: Position) => {
      const item = this.items.find((entry: Copy) => entry.id === request.id && fileKey(entry) === request.revision &&
        entry.packId === request.packId);
      if (item) {
        item.offset = request.offset;
        item.accessed = request.accessed;
        changed = true;
      }
    });
    this.changes.clear();
    if (changed) { await lib.write('shelf', JSON.stringify(this.items)); }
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
      if (old) { await this.releaseArticle(lib, fileKey(old)); }
    } finally {
      this.busy = false;
      await this.flushPositions(lib).catch(() => {});
    }
  }
}

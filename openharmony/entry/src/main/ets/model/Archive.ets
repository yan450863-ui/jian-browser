import { webview } from '@kit.ArkWeb';
import { Article, Copy, Library, Link, stamp, validLink } from './Library';
import { canRetain, isLocalPage, originOf } from './Address';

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
  article.links = article.links.slice(0, 40).filter((link: Link) => validLink(link) &&
    canRetain(link.url) && originOf(link.url) === originOf(address) && link.title.length <= 120);
  article.pictures = article.pictures.slice(0, 6).filter((s: string) => typeof s === 'string' &&
    s.length <= 500000 && /^data:image\/jpeg;base64,[a-zA-Z0-9+/=]+$/.test(s));
  return article;
}

export function validCopy(item: Copy): boolean {
  return !!item && typeof item.id === 'string' && /^\d+-\d+$/.test(item.id) &&
    typeof item.url === 'string' && (isLocalPage(item.url) || canRetain(item.url)) &&
    typeof item.title === 'string' && typeof item.folder === 'string' && typeof item.size === 'number' &&
    typeof item.offset === 'number' && typeof item.accessed === 'number';
}

export class Archive {
  items: Copy[] = [];
  private busy: boolean = false;

  async load(lib: Library): Promise<void> {
    const data = (JSON.parse(await lib.read('shelf') || '[]') as Copy[]);
    if (!Array.isArray(data) || !data.every(validCopy)) {
      throw new Error('invalid shelf');
    }
    this.items = data;
  }

  async save(lib: Library, article: Article, folder: string): Promise<void> {
    if (this.busy) {
      throw new Error('busy');
    }
    this.busy = true;
    try {
      const old = this.items.find((c: Copy) => c.url === article.url && c.folder === folder);
      const data = JSON.stringify(article);
      const item: Copy = { id: stamp(), title: article.title, url: article.url, folder: folder,
        offset: old?.offset || 0, time: Date.now(), accessed: old?.accessed || 0, size: data.length * 3 };
      const next = [item, ...this.items.filter((c: Copy) => c.id !== old?.id)];
      if (next.length > 200 || next.reduce((s: number, c: Copy) => s + c.size, 0) > 64 * 1024 * 1024) {
        throw new Error('limit');
      }
      await lib.write('article-' + item.id, data);
      try {
        await lib.write('shelf', JSON.stringify(next));
      } catch {
        await lib.deleteArticle(item.id).catch(() => {});
        throw new Error('index write failed');
      }
      this.items = next;
      if (old) {
        await lib.deleteArticle(old.id).catch(() => {});
      }
    } finally {
      this.busy = false;
    }
  }

  async read(lib: Library, item: Copy): Promise<Article> {
    const article = JSON.parse(await lib.read('article-' + item.id)) as Article;
    if (article.url !== item.url || !this.items.some((c: Copy) => c.id === item.id) ||
      !Array.isArray(article.links) || !Array.isArray(article.pictures) || typeof article.text !== 'string') {
      throw new Error('stale copy');
    }
    return article;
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
      const next = this.items.filter((c: Copy) => c.id !== id);
      await lib.write('shelf', JSON.stringify(next));
      this.items = next;
      await lib.deleteArticle(id).catch(() => {});
    } finally {
      this.busy = false;
    }
  }
}

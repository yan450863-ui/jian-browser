import { fileIo as fs, picker } from '@kit.CoreFileKit';
import { util } from '@kit.ArkTS';
import { isWebUrl, canRetain, isLocalPage } from './Address';

import { Link } from './Bookmarks';
export { Link } from './Bookmarks';

export interface Session {
  tabs: Link[];
  selected: number;
}

export interface Article {
  title: string;
  url: string;
  text: string;
  links: Link[];
  pictures: string[];
}

export interface Copy extends Link {
  id: string;
  revision?: string;
  packId?: string;
  size: number;
  offset: number;
  accessed: number;
}

export class Options {
  engine: number = 0;
  zoom: number = 100;
  font: number = 18;
  paper: number = 0;
  serif: boolean = false;
  dark: boolean = false;
  restore: boolean = true;
  images: boolean = true;
  scripts: boolean = true;
  tracking: boolean = true;
  block: boolean = true;
  history: boolean = true;
  gesture: boolean = true;
  homeCard: boolean = true;
  chooseDownload: boolean = false;
}

export function validLink(item: Link): boolean {
  return !!item && typeof item.title === 'string' && typeof item.url === 'string' &&
    isWebUrl(item.url) && (item.folder === undefined || typeof item.folder === 'string') &&
    (item.pinned === undefined || typeof item.pinned === 'boolean');
}

export function restoreLink(item: Link): boolean {
  return !!item && typeof item.title === 'string' && typeof item.url === 'string' &&
    (item.url === '' || isLocalPage(item.url) || canRetain(item.url));
}

export function matches(item: Link, filter: string): boolean {
  return (item.title + '\n' + item.url + '\n' + (item.folder || '')).toLowerCase()
    .includes(filter.trim().toLowerCase());
}

export function stamp(): string {
  return Date.now().toString() + '-' + Math.floor(Math.random() * 1000000).toString();
}

function escapeHtml(text: string): string {
  return text.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

function unescapeHtml(text: string): string {
  return text.replace(/&quot;/gi, '"').replace(/&#39;|&apos;/gi, "'").replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>').replace(/&amp;/gi, '&');
}

export function bookmarkHtml(items: Link[]): string {
  let html = '<!DOCTYPE NETSCAPE-Bookmark-file-1>\n<META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">\n<TITLE>简浏览器书签</TITLE>\n<H1>书签</H1>\n<DL><p>\n';
  let folder = '';
  for (const item of items) {
    if (folder !== (item.folder || '')) {
      if (folder) {
        html += '</DL><p>\n';
      }
      folder = item.folder || '';
      if (folder) {
        html += '<DT><H3>' + escapeHtml(folder) + '</H3>\n<DL><p>\n';
      }
    }
    html += '<DT><A HREF="' + escapeHtml(item.url) + '">' + escapeHtml(item.title) + '</A>\n';
  }
  return html + (folder ? '</DL><p>\n' : '') + '</DL><p>\n';
}

export function parseBookmarks(source: string, existing: Link[]): Link[] {
  const known = new Set<string>(existing.map((item: Link) => item.url));
  const result: Link[] = [];
  const folders: string[] = [];
  let next = '';
  const pieces = source.match(/<h3\b[^>]*>[^<]*<\/h3>|<\/?dl\b[^>]*>|<a\b[^>]*>[^<]*<\/a>/gi) || [];
  for (const part of pieces) {
    if (/^<h3/i.test(part)) {
      next = unescapeHtml(part.replace(/<[^>]*>/g, '')).trim().slice(0, 60);
    } else if (/^<dl/i.test(part)) {
      folders.push(next);
      next = '';
    } else if (/^<\/dl/i.test(part)) {
      folders.pop();
    } else {
      const attr = part.match(/\shref\s*=\s*(?:"([^"]+)"|'([^']+)')/i);
      if (!attr) {
        continue;
      }
      const url = unescapeHtml(attr[1] || attr[2]).trim();
      if (!isWebUrl(url) || url.length > 4096 || known.has(url)) {
        continue;
      }
      known.add(url);
      const name = unescapeHtml(part.replace(/<[^>]*>/g, '')).trim().slice(0, 180);
      const item: Link = { url: url, title: name || url,
        folder: folders.filter((s: string) => s.length > 0).join(' / ').slice(0, 90) };
      result.push(item);
      if (known.size > 5000) {
        throw new Error('too many bookmarks');
      }
    }
  }
  return result;
}

async function writeText(file: fs.File, content: string): Promise<void> {
  const bytes = new util.TextEncoder().encodeInto(content);
  let offset = 0;
  while (offset < bytes.byteLength) {
    const written = await fs.write(file.fd, bytes.buffer.slice(offset, bytes.byteLength));
    if (written <= 0) {
      throw new Error('incomplete write');
    }
    offset += written;
  }
  await fs.fsync(file.fd);
}

export async function saveDestination(name: string): Promise<string> {
  const options = new picker.DocumentSaveOptions();
  options.newFileNames = [name];
  const paths = await new picker.DocumentViewPicker().save(options);
  return paths[0] || '';
}

export async function saveFile(name: string, source: string, plain: boolean, destination: string = ''): Promise<boolean> {
  const uri = destination || await saveDestination(name);
  if (!uri) { return false; }
  const file = await fs.open(uri, fs.OpenMode.READ_WRITE | fs.OpenMode.TRUNC);
  try {
    if (plain) {
      await writeText(file, source);
    } else {
      await fs.copyFile(source, file.fd);
    }
  } finally {
    await fs.close(file);
  }
  return true;
}

export async function readSelectedText(): Promise<string> {
  const options = new picker.DocumentSelectOptions();
  options.maxSelectNumber = 1;
  const paths = await new picker.DocumentViewPicker().select(options);
  if (!paths.length) {
    return '';
  }
  const file = await fs.open(paths[0], fs.OpenMode.READ_ONLY);
  try {
    const size = (await fs.stat(file.fd)).size;
    if (size <= 0 || size > 8 * 1024 * 1024) {
      throw new Error('invalid size');
    }
    const data = new ArrayBuffer(size);
    if (await fs.read(file.fd, data) !== size) {
      throw new Error('partial read');
    }
    return util.TextDecoder.create('utf-8').decodeToString(new Uint8Array(data));
  } finally {
    await fs.close(file);
  }
}

// Per-file serialization prevents old progress updates from overtaking a later save.
export class Library {
  dir: string = '';
  private pending: Map<string, Promise<void>> = new Map<string, Promise<void>>();
  private locked: Set<string> = new Set<string>();

  private path(key: string): string {
    if (!this.dir || !/^[a-z0-9-]+$/.test(key)) {
      throw new Error('invalid library key');
    }
    return this.dir + '/jian-' + key + '.json';
  }

  async read(key: string): Promise<string> {
    const path = this.path(key);
    const queued = this.pending.get(key);
    if (queued) {
      await queued;
    }
    if (!await fs.access(path)) {
      return '';
    }
    return await fs.readText(path);
  }

  lock(key: string): void {
    this.locked.add(key);
  }

  private async replace(key: string, content: string): Promise<void> {
    if (this.locked.has(key)) {
      throw new Error('read failed, changes disabled');
    }
    const target = this.path(key);
    const temp = target + '.writing';
    const file = await fs.open(temp, fs.OpenMode.CREATE | fs.OpenMode.WRITE_ONLY | fs.OpenMode.TRUNC);
    try {
      await writeText(file, content);
    } finally {
      await fs.close(file);
    }
    await fs.rename(temp, target);
  }

  async write(key: string, content: string): Promise<void> {
    const previous = this.pending.get(key) || Promise.resolve();
    const job = previous.catch(() => {}).then(() => this.replace(key, content));
    this.pending.set(key, job);
    try {
      await job;
    } finally {
      if (this.pending.get(key) === job) {
        this.pending.delete(key);
      }
    }
  }

  async deleteArticle(id: string): Promise<void> {
    await fs.unlink(this.path('article-' + id));
  }

  async deleteCheckpoint(id: string): Promise<void> {
    const key = 'resume-' + id;
    await this.pending.get(key)?.catch(() => {});
    await fs.unlink(this.path(key));
  }
}

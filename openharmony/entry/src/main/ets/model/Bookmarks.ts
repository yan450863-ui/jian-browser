import { isWebUrl } from './Address';
import { requireUniqueKeys } from './Settings';

export interface Link {
  title: string;
  url: string;
  folder?: string;
  time?: number;
  offlineId?: string;
  keepActive?: boolean;
  parentIndex?: number;
  trail?: string[];
  step?: number;
  pinned?: boolean;
}

interface AndroidNode {
  '0': number;
  '1': string;
  '2': string | AndroidNode[];
  '3'?: number;
}

export function readAndroidBookmarks(raw: string): Link[] {
  const source = raw.trim();
  requireUniqueKeys(source);
  const urls = new Set<string>();
  const ids = new Set<number>();
  const links: Link[] = [];
  function append(title: string, url: string, folder: string): void {
    if (typeof title !== 'string' || typeof folder !== 'string' || typeof url !== 'string' || !isWebUrl(url) ||
      folder.length > 512 || title.length > 4096 || url.length > 4096 || urls.size >= 5000) {
      throw new Error('invalid bookmark');
    }
    if (urls.has(url)) { return; }
    urls.add(url);
    links.push({ url: url, title: title.trim() || url, folder: folder });
  }
  function visit(entries: AndroidNode[], folder: string, depth: number): void {
    if (depth > 32 || !Array.isArray(entries)) { throw new Error('invalid tree'); }
    for (const entry of entries) {
      if (!entry || typeof entry['1'] !== 'string') { throw new Error('missing title'); }
      const id = entry['3'];
      if (id !== undefined) {
        if (!Number.isSafeInteger(id) || id < 0 || ids.has(id)) { throw new Error('invalid id'); }
        ids.add(id);
      }
      const value = entry['2'];
      if (entry['0'] === 1 && Array.isArray(value)) {
        visit(value, (folder ? folder + ' / ' : '') + entry['1'], depth + 1);
      } else if (entry['0'] === 2 && typeof value === 'string') {
        append(entry['1'], value, folder);
      } else {
        throw new Error('invalid node');
      }
    }
  }
  if (source.startsWith('[')) {
    visit(JSON.parse(source) as AndroidNode[], '', 0);
  } else {
    for (const line of source.split(/\r?\n/)) {
      if (!line.trim()) { continue; }
      const record = JSON.parse(line) as Link;
      if (typeof record.folder !== 'string') { throw new Error('missing folder'); }
      append(record.title, record.url, record.folder);
    }
  }
  if (!links.length) { throw new Error('empty backup'); }
  return links;
}

class Folder {
  children: Map<string, Folder> = new Map<string, Folder>();
  entries: Link[] = [];
}

function tree(links: Link[]): Folder {
  const root = new Folder();
  for (const link of links) {
    let current = root;
    for (const part of (link.folder || '').split(' / ')) {
      if (!part) { continue; }
      let child = current.children.get(part);
      if (!child) {
        child = new Folder();
        current.children.set(part, child);
      }
      current = child;
    }
    current.entries.push(link);
  }
  return root;
}

export function androidBookmarks(links: Link[]): string {
  const root = tree(links);
  let sequence = Date.now();
  function encode(folder: Folder): string {
    const children: string[] = [];
    folder.children.forEach((child: Folder, name: string) => {
      children.push('{"0":1,"1":' + JSON.stringify(name) + ',"3":' + (++sequence) + ',"2":' + encode(child) + '}');
    });
    for (const link of folder.entries) {
      children.push('{"0":2,"1":' + JSON.stringify(link.title) + ',"3":' + (++sequence) +
        ',"2":' + JSON.stringify(link.url) + '}');
    }
    return '[' + children.join(',') + ']';
  }
  return encode(root);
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
  function emit(folder: Folder): void {
    folder.children.forEach((child: Folder, title: string) => {
      html += '<DT><H3>' + escapeHtml(title) + '</H3>\n<DL><p>\n';
      emit(child);
      html += '</DL><p>\n';
    });
    for (const entry of folder.entries) {
      html += '<DT><A HREF="' + escapeHtml(entry.url) + '">' + escapeHtml(entry.title) + '</A>\n';
    }
  }
  emit(tree(items));
  return html + '</DL><p>\n';
}

export function parseBookmarks(source: string, existing: Link[]): Link[] {
  const known = new Set<string>(existing.map((item: Link) => item.url));
  const result: Link[] = [];
  const folders: string[] = [];
  let next = '';
  const pieces = source.match(/<h3\b[^>]*>[^<]*<\/h3>|<\/?dl\b[^>]*>|<a\b[^>]*>[^<]*<\/a>/gi) || [];
  for (const part of pieces) {
    if (/^<h3/i.test(part)) {
      next = unescapeHtml(part.replace(/<[^>]*>/g, '')).trim().slice(0, 512);
    } else if (/^<dl/i.test(part)) {
      if (folders.length > 32) { throw new Error('too many folders'); }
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
        folder: folders.filter((s: string) => s.length > 0).join(' / ').slice(0, 512) };
      result.push(item);
      if (known.size > 5000) {
        throw new Error('too many bookmarks');
      }
    }
  }
  return result;
}

import { isWebUrl } from './Address';

export interface Link {
  title: string;
  url: string;
  folder?: string;
  time?: number;
  offlineId?: string;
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

export function androidBookmarks(links: Link[]): string {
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

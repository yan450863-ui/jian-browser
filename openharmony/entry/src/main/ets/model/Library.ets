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

export { Options } from './Settings';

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

export async function saveDestination(name: string, directory: string = ''): Promise<string> {
  const options = new picker.DocumentSaveOptions();
  options.newFileNames = [name];
  if (directory) { options.defaultFilePathUri = directory; }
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

export async function readSelectedText(limitMB: number = 8): Promise<string> {
  const options = new picker.DocumentSelectOptions();
  options.maxSelectNumber = 1;
  const paths = await new picker.DocumentViewPicker().select(options);
  if (!paths.length) {
    return '';
  }
  const file = await fs.open(paths[0], fs.OpenMode.READ_ONLY);
  try {
    const size = (await fs.stat(file.fd)).size;
    if (size <= 0 || size > limitMB * 1024 * 1024) {
      throw new Error('invalid size');
    }
    const data = new ArrayBuffer(size);
    const bytes = new Uint8Array(data);
    let offset = 0;
    while (offset < size) {
      const block = new ArrayBuffer(Math.min(262144, size - offset));
      const count = await fs.read(file.fd, block);
      if (count <= 0) { throw new Error('partial read'); }
      bytes.set(new Uint8Array(block, 0, count), offset);
      offset += count;
    }
    return util.TextDecoder.create('utf-8', { fatal: true }).decodeToString(bytes);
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

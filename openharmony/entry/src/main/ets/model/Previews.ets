import { image } from '@kit.ImageKit';
import { util } from '@kit.ArkTS';
import { fileIo as fs } from '@kit.CoreFileKit';
import { Library, Link, stamp } from './Library';
import { canRetain } from './Address';

interface Stored {
  url: string;
  id: string;
}

export interface Picture {
  thumbnail: string;
  icon: string;
  time: number;
}

async function encode(map: image.PixelMap, format: string, limit: number): Promise<string> {
  const packer = image.createImagePacker();
  try {
    const size = (await map.getImageInfo()).size;
    if (size.width * size.height > 1024 * 1024) { return ''; }
    const data = await packer.packToData(map, { format: format, quality: 72 });
    if (!data.byteLength || data.byteLength > limit) { return ''; }
    return 'data:' + format + ';base64,' + new util.Base64Helper().encodeToStringSync(new Uint8Array(data));
  } finally {
    await packer.release().catch(() => {});
  }
}

export async function picture(snapshot: image.PixelMap, icon: image.PixelMap | undefined): Promise<Picture> {
  const length = snapshot.getPixelBytesNumber();
  if (length < 4 || length > 4194304) { throw new Error('bad frame'); }
  const pixels = new ArrayBuffer(length);
  await snapshot.readPixelsToBuffer(pixels);
  const words = new Uint32Array(pixels, 0, Math.floor(length / 4));
  if (!words.some((pixel: number) => pixel !== words[0])) { throw new Error('empty frame'); }
  const thumbnail = await encode(snapshot, 'image/jpeg', 98304);
  const badge = icon ? await encode(icon, 'image/png', 16384).catch(() => '') : '';
  return { thumbnail: thumbnail, icon: badge, time: Date.now() };
}

// History images are memory only. Only a bookmark may own a file.
export class Previews {
  private memory: Map<string, Picture> = new Map<string, Picture>();
  private disk: Map<string, string> = new Map<string, string>();
  private queue: Promise<void> = Promise.resolve();
  private enabled: boolean = false;
  private lib: Library;
  generation: number = 0;

  constructor(lib: Library) { this.lib = lib; }

  async load(books: Link[]): Promise<void> {
    const raw = JSON.parse(await this.lib.read('previews') || '[]') as Stored[];
    if (!Array.isArray(raw) || !raw.every((x: Stored) => !!x && typeof x.url === 'string' &&
      typeof x.id === 'string' && /^\d+-\d+$/.test(x.id))) { throw new Error('bad preview index'); }
    const urls = new Set<string>(books.map((b: Link) => b.url));
    for (const item of raw) {
      if (urls.has(item.url) && canRetain(item.url)) { this.disk.set(item.url, item.id); }
    }
    if (raw.length !== this.disk.size) { await this.writeIndex(this.disk); }
    this.enabled = true;
    await this.cleanFiles();
  }

  private async cleanFiles(): Promise<void> {
    const active = new Set<string>(Array.from(this.disk.values()));
    const paths = await fs.listFile(this.lib.dir);
    for (const name of paths) {
      const match = /^jian-preview-(\d+-\d+)\.json(?:\.writing)?$/.exec(name);
      if (match && !active.has(match[1])) { await fs.unlink(this.lib.dir + '/' + name); }
    }
  }

  private writeIndex(data: Map<string, string>): Promise<void> {
    const list: Stored[] = [];
    data.forEach((id: string, url: string) => { list.push({ id: id, url: url }); });
    return this.lib.write('previews', JSON.stringify(list));
  }

  private schedule(job: () => Promise<void>): Promise<void> {
    const task = this.queue.then(job);
    this.queue = task.catch(() => {});
    return task;
  }

  async get(url: string, bookmark: boolean): Promise<Picture | undefined> {
    const cached = this.memory.get(url);
    if (cached) { return cached; }
    const id = this.disk.get(url);
    if (!bookmark || !id) { return undefined; }
    const item = JSON.parse(await this.lib.read('preview-' + id)) as Picture;
    if (id !== this.disk.get(url) || !item || typeof item.thumbnail !== 'string' ||
      !item.thumbnail.startsWith('data:image/jpeg;base64,') || typeof item.icon !== 'string' ||
      (item.icon && !item.icon.startsWith('data:image/png;base64,'))) { return undefined; }
    return item;
  }

  trim(bytes: number): void {
    let used = 0;
    const keys = Array.from(this.memory.keys()).reverse();
    for (const key of keys) {
      const value = this.memory.get(key);
      if (value) { used += (value.thumbnail.length + value.icon.length) * 2; }
      if (used > bytes) { this.memory.delete(key); }
    }
  }

  remember(url: string, value: Picture): void {
    if (!value.thumbnail || !canRetain(url)) { return; }
    this.memory.delete(url);
    this.memory.set(url, value);
    this.trim(4 * 1024 * 1024);
  }

  save(url: string): Promise<void> {
    const value = this.memory.get(url);
    const generation = this.generation;
    return this.schedule(async () => {
      if (!this.enabled || !value || generation !== this.generation || !canRetain(url)) { return; }
      const old = this.disk.get(url);
      const id = stamp();
      await this.lib.write('preview-' + id, JSON.stringify(value));
      const next = new Map<string, string>(this.disk);
      next.set(url, id);
      try { await this.writeIndex(next); }
      catch {
        await fs.unlink(this.lib.dir + '/jian-preview-' + id + '.json').catch(() => {});
        throw new Error('preview write failed');
      }
      this.disk = next;
      if (old) { await fs.unlink(this.lib.dir + '/jian-preview-' + old + '.json'); }
    });
  }

  forget(url: string): void { this.memory.delete(url); }

  prune(books: Link[], since: number = -1): Promise<void> {
    this.generation++;
    if (since >= 0) {
      this.memory.forEach((value: Picture, url: string) => {
        if (value.time >= since) { this.memory.delete(url); }
      });
    }
    const keep = new Set<string>(books.map((book: Link) => book.url));
    return this.schedule(async () => {
      if (!this.enabled) { throw new Error('unavailable index'); }
      const next = new Map<string, string>();
      this.disk.forEach((id: string, url: string) => {
        if (keep.has(url) && (since < 0 || Number(id.split('-')[0]) < since)) { next.set(url, id); }
      });
      if (next.size !== this.disk.size) {
        await this.writeIndex(next);
        this.disk = next;
      }
      await this.cleanFiles();
    });
  }
}

import { cryptoFramework } from '@kit.CryptoArchitectureKit';
import { util } from '@kit.ArkTS';
import { Library } from './Library';

interface Point {
  id: string;
  seconds: number;
  saved: number;
}

export function playbackKey(source: string): string {
  try {
    const md = cryptoFramework.createMd('SHA256');
    md.updateSync({ data: new util.TextEncoder().encodeInto(source) });
    return new util.Base64Helper().encodeToStringSync(md.digestSync().data);
  } catch { return ''; }
}

export class Playback {
  private points: Point[] = [];

  async load(lib: Library): Promise<void> {
    const values = JSON.parse(await lib.read('playback') || '[]') as Point[];
    const now = Date.now();
    if (!Array.isArray(values)) { return; }
    this.points = values.filter((p: Point) => !!p && typeof p.id === 'string' && p.id.length === 44 &&
      Number.isFinite(p.seconds) && p.seconds >= 30 && Number.isFinite(p.saved) && p.saved <= now &&
      now - p.saved < 30 * 86400000).slice(0, 24);
  }

  position(id: string): number {
    return this.points.find((entry: Point) => entry.id === id)?.seconds || 0;
  }

  update(lib: Library, id: string, seconds: number, duration: number): void {
    if (!id || !Number.isFinite(seconds) || seconds < 0) { return; }
    const clear = seconds < 30 || (duration > 0 && duration - seconds <= 12);
    const position = clear ? 0 : Math.floor(seconds);
    if (this.position(id) === position) { return; }
    this.points = this.points.filter((point: Point) => point.id !== id);
    if (!clear) {
      const point: Point = { id: id, seconds: position, saved: Date.now() };
      this.points = [point, ...this.points].slice(0, 24);
    }
    lib.write('playback', JSON.stringify(this.points)).catch(() => {});
  }

  clear(lib: Library, since: number): Promise<void> {
    this.points = this.points.filter((point: Point) => point.saved < since);
    return lib.write('playback', JSON.stringify(this.points));
  }
}

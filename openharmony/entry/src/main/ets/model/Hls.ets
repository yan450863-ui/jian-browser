import { http } from '@kit.NetworkKit';
import { util, url } from '@kit.ArkTS';
import { fileIo as fs } from '@kit.CoreFileKit';
import { cryptoFramework } from '@kit.CryptoArchitectureKit';
import { canRetain } from './Address';

const PLAYLIST_LIMIT: number = 2 * 1024 * 1024;
const SEGMENT_LIMIT: number = 32 * 1024 * 1024;
const MAX_SEGMENTS: number = 20000;
const TS_PACKET: number = 188;

export interface HlsCheckpoint {
  fingerprint: string;
  parts: number;
  segments: number;
  bytes: number;
  format?: HlsFormat;
}

export type HlsFormat = 'ts' | 'mp4';

interface HlsPart {
  address: string;
  offset: number;
  length: number;
}

export interface HlsPlan {
  fingerprint: string;
  format: HlsFormat;
  parts: HlsPart[];
  init?: HlsPart;
}

export function isHls(address: string): boolean {
  return /\.m3u8(?:[?#]|$)/i.test(address);
}

export function validHlsCheckpoint(value: HlsCheckpoint): boolean {
  return !!value && /^[a-f0-9]{64}$/.test(value.fingerprint) &&
    Number.isInteger(value.parts) && Number.isInteger(value.segments) &&
    value.parts > 0 && value.parts <= value.segments && value.segments <= MAX_SEGMENTS &&
    Number.isSafeInteger(value.bytes) &&
    (value.format === 'mp4' ? value.bytes >= 16 * (value.parts + 1) &&
      value.bytes <= SEGMENT_LIMIT * (value.parts + 1) :
      (value.format === undefined || value.format === 'ts') && value.bytes >= TS_PACKET * value.parts &&
        value.bytes <= SEGMENT_LIMIT * value.parts && value.bytes % TS_PACKET === 0);
}

function resolve(address: string, base: string): string {
  const target = url.URL.parseURL(address, base).href;
  if (!canRetain(target) || target.includes('#') || (base.startsWith('https:') && !target.startsWith('https:'))) {
    throw new Error('视频分片地址不可用于公开下载');
  }
  return target;
}

function variant(lines: string[]): string {
  let selected = '';
  let bandwidth = 0;
  for (let index = 1; index < lines.length - 1; index++) {
    const line = lines[index];
    if (!line.startsWith('#EXT-X-STREAM-INF:')) { continue; }
    const next = lines[index + 1];
    const attributes = line.slice('#EXT-X-STREAM-INF:'.length);
    const rate = Number(/(?:^|,)BANDWIDTH=(\d+)(?:,|$)/.exec(attributes)?.[1] || 0);
    if (rate <= bandwidth || !next || next.startsWith('#') || /(?:^|,)(AUDIO|VIDEO)=/.test(attributes)) {
      continue;
    }
    selected = next;
    bandwidth = rate;
  }
  return selected;
}

function part(address: string, range: string, previous?: HlsPart): HlsPart {
  if (!range) { return { address: address, offset: 0, length: 0 }; }
  const match = /^(\d+)(?:@(\d+))?$/.exec(range);
  const length = Number(match?.[1]);
  const offset = match?.[2] !== undefined ? Number(match[2]) :
    previous?.address === address && previous.length > 0 ? previous.offset + previous.length : -1;
  if (!Number.isSafeInteger(length) || length <= 0 || length > SEGMENT_LIMIT ||
    offset < 0 || !Number.isSafeInteger(offset + length)) {
    throw new Error('视频分片的字节范围无效');
  }
  return { address: address, offset: offset, length: length };
}

function segments(lines: string[], address: string, hash: string): HlsPlan {
  if (!lines.includes('#EXT-X-ENDLIST') || lines.includes('#EXT-X-PLAYLIST-TYPE:EVENT')) {
    throw new Error('此下载仅支持已结束的 HLS 点播');
  }
  const parts: HlsPart[] = [];
  let init: HlsPart | undefined;
  let range = '';
  let pending = false;
  for (const line of lines) {
    if (line === '#EXT-X-KEY:METHOD=NONE') { continue; }
    if (/^#EXT-X-(KEY|SESSION-KEY)(:|$)/.test(line)) {
      throw new Error('此视频使用加密，请在原网页观看');
    }
    if (/^#EXT-X-(DISCONTINUITY|GAP|DEFINE|I-FRAMES-ONLY)(:|$)/.test(line)) {
      throw new Error('此下载目前只支持连续的音视频分片');
    }
    if (line === '#EXT-X-ENDLIST') { break; }
    if (line.startsWith('#EXT-X-MAP:')) {
      const attrs = line.slice('#EXT-X-MAP:'.length);
      const uri = /(?:^|,)URI="([^"]+)"(?:,|$)/.exec(attrs)?.[1];
      const byteRange = /(?:^|,)BYTERANGE="([^"]+)"(?:,|$)/.exec(attrs)?.[1];
      if (init || parts.length || !uri || (!byteRange && /(?:^|,)BYTERANGE=/.test(attrs))) {
        throw new Error('分段 MP4 需要一个共用的视频初始化段');
      }
      init = part(resolve(uri, address), byteRange || '');
    } else if (line.startsWith('#EXT-X-BYTERANGE:')) {
      if (!pending || range) { throw new Error('视频分片的字节范围无效'); }
      range = line.slice('#EXT-X-BYTERANGE:'.length);
      if (!range) { throw new Error('视频分片的字节范围无效'); }
    } else if (line.startsWith('#EXTINF:')) {
      if (pending) { throw new Error('视频清单缺少分片地址'); }
      pending = true;
    } else if (line && !line.startsWith('#')) {
      if (!pending || parts.length >= MAX_SEGMENTS) { throw new Error('视频分片数量无效或超出限制'); }
      parts.push(part(resolve(line, address), range, parts[parts.length - 1]));
      range = '';
      pending = false;
    }
  }
  if (!parts.length || pending) { throw new Error('视频清单不完整'); }
  return { fingerprint: hash, format: init ? 'mp4' : 'ts', parts: parts, init: init };
}

function checkMp4(buffer: ArrayBuffer, init: boolean): void {
  const view = new DataView(buffer);
  const first = init ? 0x66747970 : 0x6d6f6f66; // ftyp or moof
  const second = init ? 0x6d6f6f76 : 0x6d646174; // moov or mdat
  let found = false;
  let paired = false;
  let offset = 0;
  while (offset + 8 <= view.byteLength) {
    let size = view.getUint32(offset);
    const type = view.getUint32(offset + 4);
    if (size === 1 && offset + 16 <= view.byteLength && view.getUint32(offset + 8) === 0) {
      size = view.getUint32(offset + 12);
      if (size < 16) { break; }
    }
    if (size < 8 || offset + size > view.byteLength) { break; }
    found = found || type === first;
    paired = paired || (found && type === second);
    offset += size;
  }
  if (!paired || offset !== view.byteLength) { throw new Error('分段 MP4 数据不完整'); }
}

async function append(fd: number, buffer: ArrayBuffer): Promise<void> {
  let offset = 0;
  while (offset < buffer.byteLength) {
    const count = await fs.write(fd, offset ? buffer.slice(offset) : buffer);
    if (count <= 0) { throw new Error('视频写入中断'); }
    offset += count;
  }
}

async function fingerprint(body: string, address: string): Promise<string> {
  const digest = cryptoFramework.createMd('SHA256');
  await digest.update({ data: new util.TextEncoder().encodeInto(address + '\n' + body) });
  const result = await digest.digest();
  return Array.from(result.data).map((byte: number) => byte.toString(16).padStart(2, '0')).join('');
}

export class HlsJob {
  cancelled: boolean = false;
  finishing: boolean = false;
  private paused: boolean = false;
  private wake?: () => void;

  pause(paused: boolean): void {
    this.paused = paused;
    if (!paused) { this.wake?.(); }
  }

  cancel(): void {
    this.cancelled = true;
    this.wake?.();
  }

  async ready(): Promise<void> {
    if (this.paused && !this.cancelled) {
      await new Promise<void>((resume: () => void) => { this.wake = resume; });
      this.wake = undefined;
    }
    if (this.cancelled) { throw new Error('已取消'); }
  }

  private async get(address: string, limit: number, part?: HlsPart): Promise<ArrayBuffer> {
    const ranged = !!part?.length;
    const end = part ? part.offset + part.length - 1 : 0;
    const options: http.HttpRequestOptions = {
      method: http.RequestMethod.GET, expectDataType: http.HttpDataType.ARRAY_BUFFER,
      usingCache: false, connectTimeout: 8000, readTimeout: 12000, maxLimit: limit
    };
    if (ranged && part) {
      options.header = { 'Range': 'bytes=' + part.offset + '-' + end, 'Accept-Encoding': 'identity' };
    }
    for (let attempt = 0; attempt < 3; attempt++) {
      await this.ready();
      const request = http.createHttp();
      let response: http.HttpResponse | undefined;
      try {
        response = await request.request(address, options);
      } catch {
        // Retry when the connection ends before a complete response.
      } finally {
        request.destroy();
      }
      if (this.cancelled) { throw new Error('已取消'); }
      if (response?.responseCode === (ranged ? 206 : 200)) {
        const body = response.result;
        if (!(body instanceof ArrayBuffer) || body.byteLength === 0 || body.byteLength > limit) {
          throw new Error('视频数据为空或超出大小限制');
        }
        if (ranged && part) {
          const headers = response.header as Record<string, string>;
          const key = Object.keys(headers).find((name: string) => name.toLowerCase() === 'content-range');
          const actual = key ? /^bytes (\d+)-(\d+)\/(\d+|\*)$/i.exec(headers[key]) : null;
          if (!actual || Number(actual[1]) !== part.offset || Number(actual[2]) !== end ||
            (actual[3] !== '*' && Number(actual[3]) <= end) || body.byteLength !== part.length) {
            throw new Error('服务器返回了不完整的视频字节范围');
          }
        }
        return body;
      }
      const code = response?.responseCode || 0;
      if (code && code !== 408 && code !== 429 && code < 500) {
        throw new Error('无法读取公开的 HLS 资源（HTTP ' + code + '）');
      }
      if (attempt < 2) { await new Promise<void>((done: () => void) => { setTimeout(done, 700 * (attempt + 1)); }); }
    }
    throw new Error('网络重试后仍无法读取 HLS 资源');
  }

  async plan(source: string): Promise<HlsPlan> {
    let address = source;
    for (let depth = 0; depth < 3; depth++) {
      const bytes = await this.get(address, PLAYLIST_LIMIT);
      const body = util.TextDecoder.create('utf-8').decodeToString(new Uint8Array(bytes)).replace(/^\uFEFF/, '');
      const lines = body.split(/\r?\n/).map((line: string) => line.trim());
      if (lines[0] !== '#EXTM3U') { throw new Error('地址未返回 HLS 视频清单'); }
      if (lines.some((line: string) => line.startsWith('#EXT-X-SESSION-KEY:'))) {
        throw new Error('此视频使用加密，请在原网页观看');
      }
      if (!lines.some((line: string) => line.startsWith('#EXT-X-STREAM-INF:'))) {
        return segments(lines, address, await fingerprint(body, address));
      }
      const next = variant(lines);
      if (!next) { throw new Error('此清单没有可合并下载的音视频版本'); }
      address = resolve(next, address);
    }
    throw new Error('视频清单嵌套过深');
  }

  async download(plan: HlsPlan, path: string, saved: HlsCheckpoint | undefined,
    onProgress: (value: HlsCheckpoint) => Promise<void>): Promise<void> {
    if (saved && (saved.fingerprint !== plan.fingerprint || saved.segments !== plan.parts.length ||
      (saved.format || 'ts') !== plan.format)) {
      throw new Error('视频清单已变化，请重新下载');
    }
    await this.ready();
    const file = await fs.open(path, fs.OpenMode.WRITE_ONLY | fs.OpenMode.APPEND |
      (saved ? 0 : fs.OpenMode.CREATE | fs.OpenMode.TRUNC));
    try {
      let bytes = saved?.bytes || 0;
      if (saved) {
        const length = (await fs.stat(file.fd)).size;
        if (length < bytes) { throw new Error('分片断点已丢失，请重新下载'); }
        if (length > bytes) { await fs.truncate(file.fd, bytes); }
      } else if (plan.init) {
        const buffer = await this.get(plan.init.address, SEGMENT_LIMIT, plan.init);
        checkMp4(buffer, true);
        await this.ready();
        await append(file.fd, buffer);
        bytes = buffer.byteLength;
      }
      for (let index = saved?.parts || 0; index < plan.parts.length; index++) {
        const segment = plan.parts[index];
        const buffer = await this.get(segment.address, SEGMENT_LIMIT, segment);
        if (plan.format === 'mp4') {
          checkMp4(buffer, false);
        } else {
          const data = new Uint8Array(buffer);
          if (data.length % TS_PACKET !== 0 || data[0] !== 0x47 ||
            data[data.length - TS_PACKET] !== 0x47 || (data.length > TS_PACKET && data[TS_PACKET] !== 0x47)) {
            throw new Error('此分片不是完整的 MPEG-TS 数据');
          }
        }
        await this.ready();
        await append(file.fd, buffer);
        await fs.fsync(file.fd);
        bytes += buffer.byteLength;
        await onProgress({ fingerprint: plan.fingerprint, parts: index + 1, segments: plan.parts.length,
          bytes: bytes, format: plan.format });
      }
    } finally {
      await fs.close(file);
    }
  }
}

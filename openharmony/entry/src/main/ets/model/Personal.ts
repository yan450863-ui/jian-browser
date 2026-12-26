import { canRetain, isWebUrl, originOf } from './Address';

export interface Shortcut {
  title: string;
  url: string;
}

export function defaultShortcuts(): Shortcut[] {
  return [
    { title: '必应', url: 'https://cn.bing.com/' },
    { title: '百度', url: 'https://www.baidu.com/' },
    { title: 'GitHub', url: 'https://github.com/yan450863-ui/jian-browser' },
    { title: '开源鸿蒙', url: 'https://www.openharmony.cn/' }
  ];
}

export class StartOptions {
  mode: number = 0;
  address: string = '';
  background: number = 0;
  shortcuts: Shortcut[] = defaultShortcuts();
  search: string = '';
  customSearch: boolean = false;
}

export function validSearch(value: string): boolean {
  return value.length <= 1024 && /^https:\/\/[^/?#%]+\/[^#]*%s[^#]*$/i.test(value) &&
    isWebUrl(value) && value.split('%s').length === 2;
}

export function readStart(raw: string): StartOptions {
  const s = JSON.parse(raw) as StartOptions;
  if (!s || ![0, 1, 2].includes(s.mode) || ![0, 1, 2, 3].includes(s.background) ||
    typeof s.address !== 'string' || (s.mode === 2 || s.address) && !canRetain(s.address) ||
    typeof s.search !== 'string' || typeof s.customSearch !== 'boolean' ||
    (s.search || s.customSearch) && !validSearch(s.search) ||
    !Array.isArray(s.shortcuts) || s.shortcuts.length > 12 || !s.shortcuts.every((v: Shortcut) =>
      !!v && typeof v.title === 'string' && !!v.title.trim() && v.title.length <= 32 &&
        typeof v.url === 'string' && canRetain(v.url))) {
    throw new Error('invalid homepage');
  }
  return s;
}

export interface SiteRule {
  origin: string;
  noScripts: boolean;
  noImages: boolean;
  noPopups: boolean;
  blockSensors?: boolean;
  blockFill?: boolean;
  exemptAds: boolean;
}

export function readSites(raw: string): SiteRule[] {
  const data = JSON.parse(raw) as SiteRule[];
  if (!Array.isArray(data) || data.length > 500 || !data.every((s: SiteRule) =>
    !!s && typeof s.origin === 'string' && !!s.origin && s.origin === originOf(s.origin) &&
    (s.blockSensors === undefined || typeof s.blockSensors === 'boolean') &&
    (s.blockFill === undefined || typeof s.blockFill === 'boolean') &&
    [s.noScripts, s.noImages, s.noPopups, s.exemptAds].every((v: boolean) => typeof v === 'boolean'))) {
    throw new Error('invalid site rules');
  }
  return data;
}

// Preserve the original encoding, order and fragment. Signed links must remain byte-for-byte intact.
export function cleanLink(address: string): string {
  if (!isWebUrl(address)) { return address; }
  const hash = address.indexOf('#');
  const url = hash < 0 ? address : address.slice(0, hash);
  const query = url.indexOf('?');
  if (query < 0 || url.slice(query).includes(';')) { return address; }
  const keep: string[] = [];
  let changed = false;
  for (const pair of url.slice(query + 1).split('&')) {
    let name = '';
    try { name = decodeURIComponent(pair.split('=')[0]).toLowerCase(); } catch { return address; }
    if (/^(signature|sig|sign|token|access_token|auth|auth_token|key|api_key|x-(amz|goog|oss)-signature|key-pair-id)$/.test(name)) {
      return address;
    }
    if (/^(utm_(source|medium|campaign|id|term|content)|fbclid|gclid|dclid|msclkid|ttclid)$/.test(name)) {
      changed = true;
    } else { keep.push(pair); }
  }
  if (!changed) { return address; }
  return url.slice(0, query) + (keep.some((s: string) => !!s) ? '?' + keep.join('&') : '') +
    (hash < 0 ? '' : address.slice(hash));
}

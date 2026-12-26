// Only an explicit web address or a search may leave the address field.
export const GUIDE: string = 'resource://rawfile/coast.html';
export const LAKE: string = 'resource://rawfile/lake.html';

export function isLocalPage(url: string): boolean {
  return url === GUIDE || url === LAKE;
}

export function isWebUrl(url: string): boolean {
  return /^https?:\/\/[^\s\\/?#@]+([/?#][^\s\\]*)?$/i.test(url);
}

export const ENGINES: string[] = ['必应', '百度', 'Google', 'DuckDuckGo', '搜狗', '360 搜索', 'Yandex', 'Naver', 'Qwant', 'StartPage', '必应国际'];
const SEARCH: string[] = ['https://cn.bing.com/search?q=', 'https://www.baidu.com/s?wd=',
  'https://www.google.com/search?q=', 'https://duckduckgo.com/?q=', 'https://www.sogou.com/web?query=',
  'https://www.so.com/s?q=', 'https://yandex.com/search/?text=', 'https://m.search.naver.com/search.naver?query=',
  'https://qwant.com/?q=', 'https://startpage.com/sp/search?query=', 'https://www.bing.com/search?ensearch=1&q='];

export function originOf(url: string): string {
  if (!isWebUrl(url)) {
    return '';
  }
  const origin = url.split(/[?#]/)[0].split('/').slice(0, 3).join('/').toLowerCase();
  return origin.replace(origin.startsWith('https:') ? /:443$/ : /:80$/, '');
}

export function canRetain(url: string): boolean {
  if (!isWebUrl(url) || url.length > 4096) {
    return false;
  }
  try {
    return !/(?:[./?&#=_-])(?:signin|login|oauth2?|sso|callback|auth|checkout|pay(?:ment)?|passport|reset|forgot|password|access_token|code|token|key|session(?:id)?|ticket|signature|sig|secret|credential|x-amz-[a-z-]+)(?:[./?&#=_-]|$)/i.test(decodeURIComponent(url));
  } catch {
    return false;
  }
}

export function destination(input: string, engine: number = 0, custom: string = ''): string {
  const text = input.trim();
  if (!text || text.length > 4096 || /[\u0000-\u001f\u007f\\]/.test(text)) {
    return '';
  }
  if (/^https?:\/\//i.test(text)) {
    return isWebUrl(text) ? text : '';
  }
  // Reject unsupported schemes and embedded credentials before considering search.
  if (/^(localhost|(?:[\w-]+\.)+[\w-]+|\[[0-9a-f:]+\])(:\d{1,5})?([/?#][^\s]*)?$/i.test(text)) {
    return 'https://' + text;
  }
  if (/^[a-z][a-z0-9+.-]*:/i.test(text) || /^[^\s/?#]*@/.test(text) || text.startsWith('//')) {
    return '';
  }
  try {
    if (custom) {
      const result = custom.replace('%s', encodeURIComponent(text));
      return isWebUrl(result) && result.length <= 8192 ? result : '';
    }
    return (SEARCH[engine] || SEARCH[0]) + encodeURIComponent(text);
  } catch {
    return '';
  }
}

// Compare destinations without changing the text a user typed or the URL we open.
export function suggestionKey(url: string): string {
  const match = /^(https?:\/\/[^/?#]+)(.*)$/i.exec(url);
  if (!match) { return url; }
  const path = match[2];
  return originOf(match[1]) + (path.startsWith('/') ? path : '/' + path);
}

export function displayAddress(url: string): string {
  if (isLocalPage(url)) {
    return url === GUIDE ? '沿途 · 去看灯塔' : '沿途 · 林间泛舟';
  }
  return url === 'about:blank' ? '' : url;
}

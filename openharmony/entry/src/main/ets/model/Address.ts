// Only an explicit web address or a search may leave the address field.
export const GUIDE: string = 'resource://rawfile/coast.html';
export const LAKE: string = 'resource://rawfile/lake.html';

export function isLocalPage(url: string): boolean {
  return url === GUIDE || url === LAKE;
}

export function isWebUrl(url: string): boolean {
  return /^https?:\/\/[^\s\\/?#@]+([/?#][^\s\\]*)?$/i.test(url);
}

export function destination(input: string): string {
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
  return 'https://cn.bing.com/search?q=' + encodeURIComponent(text);
}

export function displayAddress(url: string): string {
  if (isLocalPage(url)) {
    return url === GUIDE ? '沿途 · 去看灯塔' : '沿途 · 林间泛舟';
  }
  return url === 'about:blank' ? '' : url;
}

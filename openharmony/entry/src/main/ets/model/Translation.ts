import { originOf } from './Address';

export function segments(text: string): string[] {
  const body = text.trim();
  const chunks: string[] = [];
  let offset = 0;
  while (offset < body.length) {
    const part = body.slice(offset, offset + 1500);
    let end = part.length;
    if (offset + end < body.length) {
      const boundary = Math.max(part.lastIndexOf('\n'), part.lastIndexOf('。'), part.lastIndexOf('. '), part.lastIndexOf(' '));
      if (boundary >= 750) { end = boundary + 1; }
      if (/[\uD800-\uDBFF]/.test(part[end - 1])) { end--; }
    }
    const value = part.slice(0, end).trim();
    if (value) { chunks.push(value); }
    offset += Math.max(1, end);
  }
  return chunks;
}

export function translatorOrigin(provider: number, url: string): boolean {
  const origin = originOf(url);
  return provider === 0 ? ['https://www.bing.com', 'https://cn.bing.com'].includes(origin) :
    origin === 'https://translate.google.com';
}

// Match the result fields used by the Android selection translator.
export function resultScript(provider: number): string {
  return provider === 0 ?
    "(()=>{const out=document.querySelector('#tta_output_ta');return (out?.value||out?.innerText||'').slice(0,6000)})()" :
    "(()=>{const parts=document.querySelectorAll('span.ryNqvb');return (parts.length?Array.from(parts,e=>e.innerText).join(''):" +
    "document.querySelector('.result-container,[jsname=W297wb]')?.innerText||'').slice(0,6000)})()";
}

import { canRetain, originOf } from './Address';

export interface SiteScript {
  origin: string;
  source: string;
}

export const SCRIPT_LENGTH: number = 65536;
export const SCRIPT_COUNT: number = 32;

export function scriptSite(address: string): string {
  return address.startsWith('https://') && canRetain(address) ? originOf(address) : '';
}

export function readSiteScripts(raw: string): SiteScript[] {
  const scripts = JSON.parse(raw) as SiteScript[];
  const seen = new Set<string>();
  if (!Array.isArray(scripts) || scripts.length > SCRIPT_COUNT) { throw new Error('invalid script list'); }
  for (const item of scripts) {
    if (!item || typeof item.origin !== 'string' || !item.origin || item.origin !== scriptSite(item.origin) ||
      seen.has(item.origin) || typeof item.source !== 'string' || item.source.length > SCRIPT_LENGTH ||
      !item.source.trim()) { throw new Error('invalid script'); }
    seen.add(item.origin);
  }
  return scripts;
}

// Only the browser initiates execution. A navigation between confirmation and dispatch cancels it.
export function pageScript(item: SiteScript, address: string): string {
  if (!item.origin || item.origin !== scriptSite(address)) { throw new Error('wrong site'); }
  return '(() => { if (window !== top || location.origin !== ' + JSON.stringify(item.origin) +
    ' || location.href !== ' + JSON.stringify(address) +
    ' || document.querySelector("input[type=password],input[autocomplete=one-time-code]")) return "skip";' +
    'try { Function(' + JSON.stringify(item.source) + ')(); return "ok"; } catch { return "error"; } })()';
}

const DEFAULT_DOMAINS: string[] = ['doubleclick.net', 'googlesyndication.com', 'google-analytics.com',
  'adservice.google.com', 'ads.yahoo.com', 'cpro.baidu.com', 'hm.baidu.com', 'pos.baidu.com'];

export interface ParsedRules {
  domains: string[];
  skipped: number;
}

export function parseDomains(input: string): ParsedRules {
  const unique = new Set<string>();
  let skipped = 0;
  for (const line of input.split(/\r?\n/)) {
    const value = line.trim().toLowerCase();
    if (!value || /^[!#\[]/.test(value)) { continue; }
    const candidate = value.replace(/^(?:0\.0\.0\.0|127\.0\.0\.1|::1)\s+/, '').replace(/\s+#.*$/, '');
    const host = candidate.startsWith('||') && candidate.endsWith('^') ? candidate.slice(2, -1) : candidate;
    if (host.length > 253 || !/^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$/.test(host)) {
      skipped++;
      continue;
    }
    unique.add(host);
    if (unique.size > 30000) { throw new Error('too many domains'); }
  }
  return { domains: Array.from(unique), skipped: skipped };
}

export class RequestFilter {
  private domains: Set<string> = new Set<string>(DEFAULT_DOMAINS);

  replace(domains: string[]): void {
    this.domains = new Set<string>([...DEFAULT_DOMAINS, ...domains]);
  }

  matches(address: string): boolean {
    const match = /^https?:\/\/([a-z0-9.-]{1,254})(?::\d+)?(?:[/?#]|$)/i.exec(address);
    if (!match) { return false; }
    let host = match[1].toLowerCase().replace(/\.$/, '');
    let dot = host.indexOf('.');
    while (dot > 0) {
      if (this.domains.has(host)) { return true; }
      host = host.slice(dot + 1);
      dot = host.indexOf('.');
    }
    return false;
  }
}

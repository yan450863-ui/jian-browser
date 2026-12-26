import { parseDomains, ParsedRules } from './Filters';
import { Options, parseSettings, androidSettings, RestoredSettings, exportAndroid } from './Settings';
import { Link, bookmarkHtml, androidBookmarks, readAndroidBookmarks, parseBookmarks } from './Bookmarks';

@Concurrent
export function readBooks(source: string, native: boolean, existing: Link[]): Link[] {
  return native ? readAndroidBookmarks(source) : parseBookmarks(source, existing);
}

@Concurrent
export function writeBooksText(links: Link[], native: boolean): string {
  return native ? androidBookmarks(links) : bookmarkHtml(links);
}

@Concurrent
export function readOptions(source: string, current: string): RestoredSettings {
  try {
    return { options: parseSettings(source), names: [], skipped: -1 };
  } catch {
    return androidSettings(source, parseSettings(current));
  }
}

@Concurrent
export function writeOptions(source: string, native: boolean): string {
  const options = parseSettings(source);
  return native ? exportAndroid(options) : JSON.stringify(options);
}

@Concurrent
export function readDomains(input: string): ParsedRules {
  return parseDomains(input);
}

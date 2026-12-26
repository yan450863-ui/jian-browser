import { requireUniqueKeys } from './Settings';

const REPOSITORY: string = 'yan450863-ui/jian-browser';
const PATH: string = 'updates/openharmony.json';
const BUNDLE: string = 'cn.jianbrowser.openharmony';
export const PROJECT_URL: string = 'https://github.com/' + REPOSITORY;
export const UPDATE_URL: string = 'https://raw.githubusercontent.com/' + REPOSITORY + '/main/' + PATH;
export const UPDATE_API: string = 'https://api.github.com/repos/' + REPOSITORY + '/contents/' + PATH + '?ref=main';
export const UPDATE_LIMIT: number = 16384;
const DAY: number = 24 * 60 * 60 * 1000;

export interface OpenHarmonyRelease {
  schema: number;
  bundleName: string;
  versionName: string;
  versionCode: number;
  releaseUrl: string;
  downloadUrl: string;
  size: number;
  sha256: string;
}

export interface UpdateRecord {
  checkedAt: number;
  installedCode: number;
  release: OpenHarmonyRelease;
}

// The repository also ships Android. Never use the generic /releases/latest link.
export function releasePage(version: string): string {
  if (!/^\d{1,6}\.\d{1,6}\.\d{1,6}$/.test(version)) { throw new Error('version'); }
  return PROJECT_URL + '/releases/tag/openharmony-v' + version;
}

export function hapUrl(version: string): string {
  return releasePage(version).replace('/releases/tag/', '/releases/download/') +
    '/jian-browser-openharmony-' + version + '.hap';
}

export function parseRelease(raw: string): OpenHarmonyRelease {
  if (!raw || raw.length > UPDATE_LIMIT) { throw new Error('size'); }
  requireUniqueKeys(raw);
  const item = JSON.parse(raw) as OpenHarmonyRelease;
  if (!item || item.schema !== 1 || item.bundleName !== BUNDLE ||
    !Number.isSafeInteger(item.versionCode) || item.versionCode < 1 || item.versionCode > 2147483647 ||
    typeof item.versionName !== 'string' || item.releaseUrl !== releasePage(item.versionName) ||
    item.downloadUrl !== hapUrl(item.versionName) || !Number.isSafeInteger(item.size) ||
    item.size < 1 || item.size > 512 * 1024 * 1024 ||
    typeof item.sha256 !== 'string' || !/^[a-f0-9]{64}$/i.test(item.sha256)) {
    throw new Error('invalid OpenHarmony release');
  }
  return item;
}

export function readUpdateRecord(raw: string, installedCode: number): UpdateRecord | undefined {
  if (!raw || raw.length > UPDATE_LIMIT * 2) { return undefined; }
  try {
    const record = JSON.parse(raw) as UpdateRecord;
    if (record.installedCode !== installedCode || !Number.isSafeInteger(record.checkedAt) ||
      record.checkedAt <= 0) { return undefined; }
    record.release = parseRelease(JSON.stringify(record.release));
    return record;
  } catch {
    return undefined;
  }
}

export function checkDue(record: UpdateRecord | undefined, now: number): boolean {
  return !record || now < record.checkedAt || now - record.checkedAt >= DAY;
}

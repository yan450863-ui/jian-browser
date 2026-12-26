import { canRetain, destination, isWebUrl } from './Address';

export const RANGES: string[] = ['最近 1 小时', '最近 24 小时', '最近 2 天', '最近 7 天', '最近 30 天', '最近 365 天', '全部时间'];
const HOURS: number[] = [1, 24, 48, 168, 720, 8760, 0];

export function cutoff(index: number, now: number): number {
  if (!Number.isInteger(index) || index < 0 || index >= HOURS.length) { throw new Error('invalid range'); }
  return HOURS[index] ? now - HOURS[index] * 3600000 : 0;
}

export interface Recent {
  input: string;
  time: number;
}

export function keepInput(raw: string): boolean {
  const input = raw.trim();
  if (!input || input.length > 2048 || /[\u0000-\u001f\u007f@]/.test(input)) { return false; }
  const address = destination(input);
  return canRetain(address) && (!isWebUrl(input) || canRetain(input));
}

export function recentInputs(list: Recent[], raw: string, time: number): Recent[] {
  const input = raw.trim();
  if (!keepInput(input)) { return list; }
  const record: Recent = { input: input, time: time };
  return [record, ...list.filter((entry: Recent) => entry.input !== input)].slice(0, 10);
}

export function readInputs(raw: string): Recent[] {
  const rows = JSON.parse(raw || '[]') as Recent[];
  if (!Array.isArray(rows) || rows.length > 10 || !rows.every((entry: Recent) =>
    !!entry && typeof entry.input === 'string' && keepInput(entry.input) &&
    Number.isSafeInteger(entry.time) && entry.time > 0)) { throw new Error('invalid inputs'); }
  return rows;
}

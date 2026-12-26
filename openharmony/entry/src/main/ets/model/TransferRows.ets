export interface Transfer {
  id: string;
  name: string;
  url: string;
  status: string;
  received: number;
  total: number;
  speed: number;
  time: number;
  hidden?: boolean;
  checkpoint?: boolean;
  hls?: boolean;
  parts?: number;
  segments?: number;
  error?: string;
  label?: string;
}

export const TYPES: string[] = ['全部类型', '视频', '音频', '文档', '图片', '其他'];
export const SORTS: string[] = ['最新优先', '最早优先', '较大优先', '较小优先', '名称排序'];

export function fileType(name: string): string {
  if (/\.(mp4|m4v|mkv|mov|ts|avi|webm|flv|3gp)$/i.test(name)) { return '视频'; }
  if (/\.(m4a|mp3|ogg|wav|aac|opus|flac|wma)$/i.test(name)) { return '音频'; }
  if (/\.(docx?|xlsx?|pptx?|pdf|txt|html?|md|csv|json|epub|rtf|odt)$/i.test(name)) { return '文档'; }
  if (/\.(jpe?g|png|bmp|webp|avif|gif|heic|svg|tiff?)$/i.test(name)) { return '图片'; }
  return '其他';
}

export function filterTasks(items: Transfer[], query: string, status: string, type: number, sort: number): Transfer[] {
  const keyword = query.trim().toLowerCase();
  const filtered = items.filter((row: Transfer) => {
    if (!!row.hidden !== (status === '已存文件') || (type && fileType(row.name) !== TYPES[type])) {
      return false;
    }
    if (keyword && !((row.label || '') + ' ' + row.name + ' ' + row.url).toLowerCase().includes(keyword)) {
      return false;
    }
    if (status === '进行中') { return running(row) || row.status === '等待重试'; }
    if (status === '已完成') { return row.status === '已完成'; }
    if (status === '失败') { return !running(row) && row.status !== '等待重试' && row.status !== '已完成'; }
    return true;
  });
  return filtered.sort((first: Transfer, second: Transfer) => {
    if (sort === 1) { return first.time - second.time; }
    if (sort === 2 || sort === 3) {
      if (first.total < 0 || second.total < 0) { return Number(first.total < 0) - Number(second.total < 0); }
      return sort === 2 ? second.total - first.total : first.total - second.total;
    }
    if (sort === 4) { return (first.label || first.name).localeCompare(second.label || second.name); }
    return second.time - first.time;
  });
}

export function running(r: Transfer): boolean {
  return r.status === '下载中' || r.status === '已暂停';
}

export const STATES: string[] = ['', '进行中', '已完成', '失败', '已存文件'];

export class DownloadFilter {
  group: string = '';
  type: number = 0;
  sort: number = 0;
}

export function readFilter(raw: string): DownloadFilter {
  const result = JSON.parse(raw) as DownloadFilter;
  if (!result || !STATES.includes(result.group) || !Number.isInteger(result.type) || !TYPES[result.type] ||
      !Number.isInteger(result.sort) || !SORTS[result.sort]) { return new DownloadFilter(); }
  return result;
}

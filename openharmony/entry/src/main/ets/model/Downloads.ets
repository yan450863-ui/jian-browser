import { webview } from '@kit.ArkWeb';
import { fileIo as fs } from '@kit.CoreFileKit';
import { util } from '@kit.ArkTS';
import { Library, stamp, saveFile, saveDestination } from './Library';
import { isWebUrl, canRetain } from './Address';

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
    if (status === '进行中') { return running(row); }
    if (status === '已完成') { return row.status === '已完成'; }
    if (status === '失败') { return !running(row) && row.status !== '已完成'; }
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

export function sizeText(bytes: number): string {
  if (bytes < 0) {
    return '未知大小';
  }
  if (bytes < 1024) {
    return bytes + ' B';
  }
  return bytes < 1048576 ? (bytes / 1024).toFixed(1) + ' KB' : (bytes / 1048576).toFixed(1) + ' MB';
}

export function running(r: Transfer): boolean {
  return r.status === '下载中' || r.status === '已暂停';
}

export function safeName(name: string): string {
  return name.replace(/[\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069<>:"/\\|?*]/g, '_')
    .replace(/^[. ]+|[. ]+$/g, '').slice(0, 160) || 'download.bin';
}

export class Downloads {
  private lib: Library;
  private rows: Transfer[] = [];
  private jobs: Map<string, webview.WebDownloadItem> = new Map<string, webview.WebDownloadItem>();
  private last: Map<string, number> = new Map<string, number>();
  private savedAt: Map<string, number> = new Map<string, number>();
  private attempts: Map<string, number> = new Map<string, number>();
  private restoring: Set<string> = new Set<string>();
  private destinations: Map<string, string> = new Map<string, string>();
  private manager?: webview.WebDownloadDelegate;
  chooseDestination: () => boolean = () => false;
  allow: (controller: webview.WebviewController) => boolean = () => true;
  private loaded: boolean = false;
  private notify: (items: Transfer[]) => void;
  private warn: (message: string) => void;
  private ask: (message: string, yes: () => void, no: () => void) => void;

  constructor(lib: Library, notify: (items: Transfer[]) => void, warn: (message: string) => void,
    ask: (message: string, yes: () => void, no: () => void) => void) {
    this.lib = lib;
    this.notify = notify;
    this.warn = warn;
    this.ask = ask;
  }

  path(row: Transfer): string {
    return this.lib.dir + '/file-' + row.id + '-' + row.name;
  }

  async load(): Promise<void> {
    const list = JSON.parse(await this.lib.read('downloads') || '[]') as Transfer[];
    if (!Array.isArray(list)) {
      throw new Error('download index');
    }
    for (const row of list) {
      if (!row || !/^\d+-\d+$/.test(row.id) || safeName(row.name) !== row.name ||
        typeof row.url !== 'string' || typeof row.status !== 'string' || typeof row.received !== 'number') {
        throw new Error('invalid record');
      }
      if (running(row) || row.status === '等待重试') {
        row.status = '已中断';
        row.speed = 0;
      }
      if (row.status === '已完成') {
        try {
          if (!await fs.access(this.path(row))) { row.status = '文件缺失'; }
        } catch {
          row.status = '暂不可用';
        }
      }
    }
    this.rows = list;
    this.loaded = true;
    this.notify(list.slice());
  }

  private refresh(save: boolean): void {
    this.notify(this.rows.slice());
    if (save) {
      this.lib.write('downloads', JSON.stringify(this.rows)).catch(() => this.warn('下载记录保存失败'));
    }
  }

  attach(controller: webview.WebviewController, incognito: boolean): webview.WebDownloadDelegate {
    if (!this.manager) {
      const manager = new webview.WebDownloadDelegate();
      this.listen(manager);
      manager.onBeforeDownload((item: webview.WebDownloadItem) => {
        const row = this.find(item);
        if (!row) { item.cancel(); }
      });
      webview.WebDownloadManager.setDownloadDelegate(manager);
      this.manager = manager;
    }
    const delegate = new webview.WebDownloadDelegate();
    delegate.onBeforeDownload((item: webview.WebDownloadItem) => {
      try {
        const url = item.getUrl();
        if (!this.loaded || incognito || !isWebUrl(url) || !this.allow(controller)) {
          item.cancel();
          this.warn(incognito ? '请在普通标签下载文件' : '无法保存此下载');
          return;
        }
        const name = safeName(item.getSuggestedFileName());
        const choose = this.chooseDestination();
        this.ask('下载「' + name + '」？\n' + sizeText(item.getTotalBytes()) +
          (choose ? ' · 选择另存位置，应用内保留原件' : ' · 保存到应用内，可在下载页导出'), async () => {
          try {
            if (!this.allow(controller)) { item.cancel(); return; }
            const uri = choose ? await saveDestination(name) : '';
            if (choose && !uri) { item.cancel(); return; }
            const row: Transfer = { id: stamp(), name: name, status: '下载中', received: 0, time: Date.now(),
              total: item.getTotalBytes(), speed: 0, url: item.getMethod() === 'GET' && canRetain(url) ? url : '' };
            if (uri) { this.destinations.set(row.id, uri); }
            this.jobs.set(row.id, item);
            this.rows.unshift(row);
            try {
              item.start(this.path(row));
              this.warn('已加入下载');
            } catch {
              row.status = '失败';
              this.jobs.delete(row.id);
              this.destinations.delete(row.id);
            }
            this.refresh(true);
          } catch {
            try { item.cancel(); } catch {}
            this.warn('下载未开始，请检查保存位置');
          }
        }, () => {
          try {
            item.cancel();
          } catch {}
        });
      } catch {
        this.warn('无法创建下载');
      }
    });
    this.listen(delegate);
    controller.setDownloadDelegate(delegate);
    return delegate;
  }

  private listen(delegate: webview.WebDownloadDelegate): void {
    delegate.onDownloadUpdated((item: webview.WebDownloadItem) => this.update(item, ''));
    delegate.onDownloadFinish((item: webview.WebDownloadItem) => this.update(item, '已完成'));
    delegate.onDownloadFailed((item: webview.WebDownloadItem) => this.update(item, '失败'));
  }

  private find(item: webview.WebDownloadItem): Transfer | undefined {
    const guid = item.getGuid();
    return this.rows.find((row: Transfer) => this.jobs.get(row.id)?.getGuid() === guid);
  }

  private checkpoint(row: Transfer, item: webview.WebDownloadItem, force: boolean): void {
    if (!row.url || /[?#]/.test(row.url) || row.received <= 0 || (!force &&
      Date.now() - (this.savedAt.get(row.id) || 0) < 5000)) { return; }
    try {
      const bytes = item.serialize();
      if (bytes.length === 0 || bytes.length > 65536) { return; }
      this.savedAt.set(row.id, Date.now());
      this.lib.write('resume-' + row.id, new util.Base64Helper().encodeToStringSync(bytes)).then(() => {
        if (!row.checkpoint && row.status !== '已完成' && row.status !== '已取消' && this.rows.includes(row)) {
          row.checkpoint = true;
          this.refresh(true);
        }
      }).catch(() => {});
    } catch {}
  }

  private forget(row: Transfer): void {
    this.attempts.delete(row.id);
    this.savedAt.delete(row.id);
    row.checkpoint = false;
    this.lib.deleteCheckpoint(row.id).catch(() => {});
  }

  private retry(row: Transfer, code: webview.WebDownloadErrorCode): boolean {
    const count = this.attempts.get(row.id) || 0;
    const transient = [webview.WebDownloadErrorCode.NETWORK_FAILED, webview.WebDownloadErrorCode.NETWORK_TIMEOUT,
      webview.WebDownloadErrorCode.NETWORK_DISCONNECTED, webview.WebDownloadErrorCode.NETWORK_SERVER_DOWN,
      webview.WebDownloadErrorCode.SERVER_CONTENT_LENGTH_MISMATCH];
    if (!transient.includes(code) || !row.url || row.received <= 0 || count >= 2 ||
      /[?#]/.test(row.url) || !this.savedAt.has(row.id)) { return false; }
    this.attempts.set(row.id, count + 1);
    row.status = '等待重试';
    setTimeout(() => {
      if (!this.rows.includes(row) || row.status !== '等待重试') { return; }
      if (row.checkpoint) {
        this.restore(row);
      } else {
        row.status = '失败';
        this.destinations.delete(row.id);
        this.refresh(true);
      }
    }, count ? 4000 : 1500);
    return true;
  }

  async restore(row: Transfer): Promise<void> {
    if (!this.manager || !row.checkpoint || this.jobs.has(row.id) || this.restoring.has(row.id)) { return; }
    this.restoring.add(row.id);
    try {
      const data = await this.lib.read('resume-' + row.id);
      const item = webview.WebDownloadItem.deserialize(new util.Base64Helper().decodeSync(data));
      const path = item.getFullPath();
      if (item.getUrl() !== row.url || !canRetain(row.url) || item.getMethod() !== 'GET' ||
        (path !== this.path(row) && path !== this.path(row) + '.crdownload') || !await fs.access(path)) {
        throw new Error('missing partial file');
      }
      if (!this.rows.some((entry: Transfer) => entry.id === row.id)) { return; }
      this.jobs.set(row.id, item);
      row.status = '下载中';
      webview.WebDownloadManager.resumeDownload(item);
      this.refresh(true);
    } catch {
      this.jobs.delete(row.id);
      this.destinations.delete(row.id);
      row.status = '已中断';
      this.warn('无法恢复断点，可以选择重新下载');
      this.refresh(true);
    } finally {
      this.restoring.delete(row.id);
    }
  }

  private update(item: webview.WebDownloadItem, result: string): void {
    try {
      const row = this.find(item);
      if (!row) {
        return;
      }
      const now = Date.now();
      const state = item.getState();
      if (!result && state === webview.WebDownloadState.IN_PROGRESS && now - (this.last.get(row.id) || 0) < 350) {
        return;
      }
      this.last.set(row.id, now);
      row.received = item.getReceivedBytes();
      row.total = item.getTotalBytes();
      row.speed = result ? 0 : item.getCurrentSpeed();
      if (result === '已完成' && row.total > 0 && row.received < row.total) {
        result = '失败';
      }
      if (result) {
        row.status = result;
        this.jobs.delete(row.id);
        this.last.delete(row.id);
        const uri = this.destinations.get(row.id);
        if (result === '已完成') {
          this.destinations.delete(row.id);
          this.forget(row);
          if (uri) {
            saveFile(row.name, this.path(row), false, uri).then(() => this.warn('已另存到所选位置'))
              .catch(() => this.warn('另存失败，文件已保存在应用内'));
          } else {
            this.warn('下载完成');
          }
        } else {
          this.checkpoint(row, item, true);
          if (!this.retry(row, item.getLastErrorCode())) {
            this.destinations.delete(row.id);
            this.warn('下载失败');
          }
        }
      } else {
        this.jobs.set(row.id, item);
        row.status = state === webview.WebDownloadState.PAUSED ? '已暂停' : '下载中';
        this.checkpoint(row, item, row.status === '已暂停');
      }
      this.refresh(!!result || row.status === '已暂停');
    } catch {
      this.warn('无法更新下载状态');
    }
  }

  control(row: Transfer, cancel: boolean): void {
    const job = this.jobs.get(row.id);
    if (!job) {
      return;
    }
    try {
      if (cancel) {
        job.cancel();
        this.jobs.delete(row.id);
        this.last.delete(row.id);
        row.status = '已取消';
        row.speed = 0;
        this.destinations.delete(row.id);
        this.forget(row);
      } else if (row.status === '已暂停') {
        job.resume();
        row.status = '下载中';
      } else {
        job.pause();
        row.status = '已暂停';
        row.speed = 0;
        this.checkpoint(row, job, true);
      }
      this.refresh(true);
    } catch {
      this.warn('此任务暂不支持该操作');
    }
  }

  rename(row: Transfer, name: string): void {
    row.label = safeName(name);
    this.refresh(true);
  }

  async recheck(): Promise<void> {
    let count = 0;
    for (const row of this.rows) {
      if (!['文件缺失', '暂不可用', '已完成'].includes(row.status)) { continue; }
      try {
        const found = await fs.access(this.path(row));
        if (found && row.status !== '已完成') { count++; }
        row.status = found ? '已完成' : '文件缺失';
      } catch {
        row.status = '暂不可用';
      }
    }
    this.refresh(true);
    this.warn('检查完成，重新找到 ' + count + ' 个文件');
  }

  async remove(ids: string[], files: boolean): Promise<void> {
    const removed = new Set<string>();
    for (const row of this.rows) {
      if (running(row) || this.restoring.has(row.id) || !ids.includes(row.id)) { continue; }
      if (row.status === '已完成') {
        if (!files) {
          row.hidden = true;
          row.url = '';
          continue;
        }
        try {
          await fs.unlink(this.path(row));
        } catch {
          this.warn('无法删除的文件已保留记录');
          continue;
        }
      }
      if (files && row.status !== '已完成') { continue; }
      this.forget(row);
      this.destinations.delete(row.id);
      removed.add(row.id);
    }
    this.rows = this.rows.filter((row: Transfer) => !removed.has(row.id));
    this.refresh(true);
  }
}

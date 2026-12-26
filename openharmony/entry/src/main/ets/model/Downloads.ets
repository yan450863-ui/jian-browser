import { webview } from '@kit.ArkWeb';
import { fileIo as fs } from '@kit.CoreFileKit';
import { Library, stamp } from './Library';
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
      if (running(row)) {
        row.status = '已中断';
        row.speed = 0;
      }
      if (row.status === '已完成' && !await fs.access(this.path(row))) {
        row.status = '文件缺失';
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
    const delegate = new webview.WebDownloadDelegate();
    delegate.onBeforeDownload((item: webview.WebDownloadItem) => {
      try {
        const url = item.getUrl();
        if (!this.loaded || incognito || !isWebUrl(url)) {
          item.cancel();
          this.warn(incognito ? '请在普通标签下载文件' : '无法保存此下载');
          return;
        }
        const name = safeName(item.getSuggestedFileName());
        this.ask('下载「' + name + '」？\n' + sizeText(item.getTotalBytes()) + ' · 保存到应用内，可在下载页导出', () => {
          try {
            const row: Transfer = { id: stamp(), name: name, status: '下载中', received: 0, time: Date.now(),
              total: item.getTotalBytes(), speed: 0, url: item.getMethod() === 'GET' && canRetain(url) ? url : '' };
            this.jobs.set(row.id, item);
            this.rows.unshift(row);
            try {
              item.start(this.path(row));
              this.warn('已加入下载');
            } catch {
              row.status = '失败';
              this.jobs.delete(row.id);
            }
            this.refresh(true);
          } catch {
            this.warn('下载请求已失效');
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
    delegate.onDownloadUpdated((item: webview.WebDownloadItem) => this.update(item, ''));
    delegate.onDownloadFinish((item: webview.WebDownloadItem) => this.update(item, '已完成'));
    delegate.onDownloadFailed((item: webview.WebDownloadItem) => this.update(item, '失败'));
    controller.setDownloadDelegate(delegate);
    return delegate;
  }

  private update(item: webview.WebDownloadItem, result: string): void {
    try {
      const guid = item.getGuid();
      const row = this.rows.find((r: Transfer) => this.jobs.get(r.id)?.getGuid() === guid);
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
      if (result) {
        row.status = result;
        this.jobs.delete(row.id);
        this.last.delete(row.id);
        this.warn(result === '已完成' ? '下载完成' : '下载失败');
      } else {
        this.jobs.set(row.id, item);
        row.status = state === webview.WebDownloadState.PAUSED ? '已暂停' : '下载中';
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
      } else if (row.status === '已暂停') {
        job.resume();
        row.status = '下载中';
      } else {
        job.pause();
        row.status = '已暂停';
        row.speed = 0;
      }
      this.refresh(true);
    } catch {
      this.warn('此任务暂不支持该操作');
    }
  }

  remove(ids: string[]): void {
    this.rows = this.rows.filter((row: Transfer) => running(row) || !ids.includes(row.id));
    this.refresh(true);
  }
}

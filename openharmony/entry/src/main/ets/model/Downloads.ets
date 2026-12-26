import { webview } from '@kit.ArkWeb';
import { fileIo as fs, fileUri, picker } from '@kit.CoreFileKit';
import { deviceInfo } from '@kit.BasicServicesKit';
import { util, taskpool } from '@kit.ArkTS';
import { Library, stamp, saveFile, saveDestination } from './Library';
import { isWebUrl, canRetain } from './Address';
import { HlsCheckpoint, HlsJob, validHlsCheckpoint } from './Hls';

import { Transfer, running } from './TransferRows';

export function sizeText(bytes: number): string {
  if (bytes < 0) {
    return '未知大小';
  }
  if (bytes < 1024) {
    return bytes + ' B';
  }
  return bytes < 1048576 ? (bytes / 1024).toFixed(1) + ' KB' : (bytes / 1048576).toFixed(1) + ' MB';
}

export function safeName(name: string): string {
  return name.replace(/[\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069<>:"/\\|?*]/g, '_')
    .replace(/^[. ]+|[. ]+$/g, '').slice(0, 160) || 'download.bin';
}

export class Downloads {
  private lib: Library;
  private rows: Transfer[] = [];
  private jobs: Map<string, webview.WebDownloadItem> = new Map<string, webview.WebDownloadItem>();
  private hlsJobs: Map<string, HlsJob> = new Map<string, HlsJob>();
  private last: Map<string, number> = new Map<string, number>();
  private savedAt: Map<string, number> = new Map<string, number>();
  private attempts: Map<string, number> = new Map<string, number>();
  private restoring: Set<string> = new Set<string>();
  private destinations: Map<string, string> = new Map<string, string>();
  private manager?: webview.WebDownloadDelegate;
  chooseDestination: () => boolean = () => false;
  allow: (controller: webview.WebviewController) => boolean = () => true;
  private loaded: boolean = false;
  private directory: string = '';
  private converting: string = '';
  onDirectory: (name: string) => void = () => {};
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

  private setDirectory(uri: string, persist: boolean): void {
    if (uri && (!uri.startsWith('file://') || /[\u0000-\u001F]/.test(uri) || uri.length > 4096)) {
      throw new Error('invalid folder');
    }
    const name = uri ? new fileUri.FileUri(uri).name : '';
    this.directory = uri;
    this.onDirectory(uri ? name || '所选位置' : '');
    if (persist) {
      this.lib.write('download-directory', uri).catch(() => this.warn('下次启动时可能需要重选保存位置'));
    }
  }

  supportsFolder(): boolean {
    // Some phone images advertise FolderSelection but their document provider rejects it.
    return ['2in1', 'pc'].includes(deviceInfo.deviceType) &&
      canIUse('SystemCapability.FileManagement.UserFileService.FolderSelection');
  }

  async chooseFolder(): Promise<boolean> {
    if (!this.supportsFolder()) { return false; }
    const options = new picker.DocumentSelectOptions();
    options.selectMode = picker.DocumentSelectMode.FOLDER;
    options.maxSelectNumber = 1;
    if (this.directory) { options.defaultFilePathUri = this.directory; }
    try {
      const dirs = await new picker.DocumentViewPicker().select(options);
      if (!dirs.length) { return false; }
      this.setDirectory(dirs[0], true);
      return true;
    } catch {
      this.warn('未更改目录，可在另存窗口选择位置');
      return false;
    }
  }

  forgetDirectory(): void {
    this.setDirectory('', true);
  }

  private async destination(name: string): Promise<string> {
    let uri = '';
    try {
      uri = await saveDestination(name, this.directory);
    } catch {
      if (!this.directory) { throw new Error('no save destination'); }
      this.warn('未能在上次目录另存，请重试或忘记上次目录');
      return '';
    }
    if (uri) {
      try {
        const parent = new fileUri.FileUri(uri).getFullDirectoryUri();
        if (parent && this.directory !== parent) { this.setDirectory(parent, true); }
      } catch { /* Some document providers expose only one file. */ }
    }
    return uri;
  }

  async exportDownload(name: string, path: string): Promise<boolean> {
    const uri = await this.destination(name);
    return !!uri && await saveFile(name, path, false, uri);
  }

  private mp4Temp(): string {
    return this.lib.dir + '/hls-export-mp4.part';
  }

  private async remuxFile(row: Transfer): Promise<number> {
    const worker = await import('./Mp4Worker');
    const input = await fs.open(this.path(row), fs.OpenMode.READ_ONLY);
    try {
      if ((await fs.stat(input.fd)).size !== row.received) { return 0; }
      const output = await fs.open(this.mp4Temp(), fs.OpenMode.CREATE | fs.OpenMode.READ_WRITE | fs.OpenMode.TRUNC);
      try {
        if (!await taskpool.execute(worker.remux, input.fd, output.fd)) { return 0; }
        await fs.fsync(output.fd);
        return (await fs.stat(output.fd)).size;
      } finally {
        await fs.close(output);
      }
    } finally {
      await fs.close(input);
    }
  }

  async makeMp4(row: Transfer): Promise<void> {
    if (this.converting || !row.hls || !row.name.endsWith('.ts') || row.status !== '已完成' ||
      !this.rows.some((item: Transfer) => item.id === row.id)) { return; }
    this.converting = row.id;
    try {
      const bytes = await this.remuxFile(row);
      if (!bytes) {
        this.warn('无法生成 MP4，请检查片源格式和剩余空间。可另存 TS 原件');
        return;
      }
      const stem = (row.label || row.name).replace(/\.(ts|mp4)$/i, '').slice(0, 150);
      const copy: Transfer = { id: stamp(), name: safeName((stem || 'video') + '.mp4'), url: '', status: '已完成',
        time: Date.now(), received: bytes, total: bytes, speed: 0, hidden: !!row.hidden };
      await fs.rename(this.mp4Temp(), this.path(copy));
      this.rows.unshift(copy);
      this.refresh(true);
      this.warn('已生成 MP4 副本，可在下载页播放或另存');
    } catch {
      this.warn('设备无法完成 MP4 封装，请检查剩余空间或另存 TS 原件');
    } finally {
      await fs.unlink(this.mp4Temp()).catch(() => {});
      this.converting = '';
    }
  }

  async load(): Promise<void> {
    await fs.unlink(this.mp4Temp()).catch(() => {});
    try { this.setDirectory(await this.lib.read('download-directory'), false); }
    catch { this.warn('上次保存位置不可用，请重新选择'); }
    const list = JSON.parse(await this.lib.read('downloads') || '[]') as Transfer[];
    if (!Array.isArray(list)) {
      throw new Error('download index');
    }
    const ids = new Set<string>();
    for (const row of list) {
      if (!row || ids.has(row.id) || !/^\d+-\d+$/.test(row.id) || safeName(row.name) !== row.name ||
        typeof row.url !== 'string' || typeof row.status !== 'string' || typeof row.received !== 'number') {
        throw new Error('invalid record');
      }
      ids.add(row.id);
      if (running(row) || row.status === '等待重试') {
        row.status = '已中断';
        row.speed = 0;
      }
      if (row.hls && !['已完成', '已取消', '文件缺失', '暂不可用'].includes(row.status)) {
        await this.recoverHls(row);
      } else if (!row.hls && row.checkpoint && row.status !== '已完成') {
        try {
          const saved = await this.resumeItem(row);
          row.received = saved.getReceivedBytes();
        } catch {
          row.checkpoint = false;
          row.status = '断点不可用';
        }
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

  startHls(url: string, controller: webview.WebviewController): void {
    if (!this.loaded || !canRetain(url) || url.includes('#') || !this.allow(controller)) {
      this.warn('此链接不可作为公开 HLS 下载');
      return;
    }
    const stem = url.split('?')[0].split('/').pop()?.replace(/\.m3u8$/i, '') || 'video';
    const name = safeName(stem.slice(0, 150) + '.ts');
    const choose = this.chooseDestination();
    this.ask('下载「' + name.slice(0, -3) + '」？\n支持公开、未加密的 MPEG-TS 和分段 MP4 点播', () => {
      if (!this.allow(controller)) { return; }
      const row: Transfer = { id: stamp(), name: name, status: '下载中', received: 0, time: Date.now(),
        total: -1, speed: 0, url: url, hls: true };
      this.rows.unshift(row);
      this.runHls(row, choose ? controller : undefined);
    }, () => {});
  }

  private partialHls(row: Transfer): string {
    return this.lib.dir + '/hls-' + row.id + '.part';
  }

  private async readHls(row: Transfer): Promise<HlsCheckpoint | undefined> {
    const body = await this.lib.read('resume-' + row.id);
    if (!body) { return undefined; }
    const value = JSON.parse(body) as HlsCheckpoint;
    if (!validHlsCheckpoint(value) || !canRetain(row.url) || !row.name.endsWith('.' + (value.format || 'ts'))) {
      throw new Error('分片断点损坏');
    }
    return value;
  }

  private applyHls(row: Transfer, value: HlsCheckpoint): void {
    row.checkpoint = true;
    row.received = value.bytes;
    row.parts = value.parts;
    row.segments = value.segments;
  }

  private async recoverHls(row: Transfer): Promise<void> {
    try {
      const saved = await this.readHls(row);
      if (!saved) { row.checkpoint = false; return; }
      if (saved.parts === saved.segments && await fs.access(this.path(row)) &&
        (await fs.stat(this.path(row))).size === saved.bytes) {
        this.applyHls(row, saved);
        row.status = '已完成';
        row.total = saved.bytes;
      } else {
        if ((await fs.stat(this.partialHls(row))).size < saved.bytes) { throw new Error('断点不完整'); }
        this.applyHls(row, saved);
      }
    } catch {
      row.checkpoint = false;
      row.status = '断点不可用';
    }
  }

  private discardHls(row: Transfer): void {
    fs.unlink(this.partialHls(row)).catch(() => {});
    this.forget(row);
  }

  private async runHls(row: Transfer, chooseFrom?: webview.WebviewController): Promise<void> {
    if (this.hlsJobs.has(row.id)) { return; }
    const job = new HlsJob();
    this.hlsJobs.set(row.id, job);
    row.status = '下载中';
    row.error = undefined;
    this.refresh(true);
    try {
      const saved = row.checkpoint ? await this.readHls(row) : undefined;
      if (row.checkpoint && !saved) { throw new Error('分片断点已丢失，请重新下载'); }
      const plan = await job.plan(row.url);
      await job.ready();
      if (!saved) {
        row.name = row.name.replace(/\.(ts|mp4)$/, '.' + plan.format);
        this.refresh(true);
      }
      if (chooseFrom) {
        const uri = this.allow(chooseFrom) ? await this.destination(row.name) : '';
        if (!uri || !this.allow(chooseFrom)) { job.cancel(); }
        await job.ready();
        this.destinations.set(row.id, uri);
      }
      await job.download(plan, this.partialHls(row), saved, async (value: HlsCheckpoint) => {
        await this.lib.write('resume-' + row.id, JSON.stringify(value));
        const first = !row.checkpoint;
        this.applyHls(row, value);
        this.refresh(first);
      });
      await job.ready();
      job.finishing = true;
      await fs.rename(this.partialHls(row), this.path(row));
      row.status = '已完成';
      row.total = row.received;
      row.checkpoint = false;
      // Keep the checkpoint until the completed index is durably saved.
      const uri = this.destinations.get(row.id);
      this.destinations.delete(row.id);
      this.lib.write('downloads', JSON.stringify(this.rows)).then(() => this.forget(row))
        .catch(() => this.warn('下载记录保存失败'));
      if (uri) {
        saveFile(row.name, this.path(row), false, uri).then(() => this.warn('已另存到所选位置'))
          .catch(() => this.warn('另存失败，文件已保存在应用内'));
      } else {
        this.warn('下载完成');
      }
      this.refresh(false);
    } catch (error) {
      if (job.cancelled) {
        row.status = '已取消';
        this.discardHls(row);
        this.destinations.delete(row.id);
      } else {
        row.status = '失败';
        row.error = error instanceof Error ? error.message : '无法保存视频';
        if (!row.checkpoint) { this.discardHls(row); }
        this.warn(row.error);
      }
      this.refresh(true);
    } finally {
      this.hlsJobs.delete(row.id);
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
            const uri = choose ? await this.destination(name) : '';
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
        if (!row.checkpoint && row.status !== '已完成' && row.status !== '已取消' && this.rows.some((entry: Transfer) => entry.id === row.id)) {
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
      if (!this.rows.some((entry: Transfer) => entry.id === row.id) || row.status !== '等待重试') { return; }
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

  private async resumeItem(row: Transfer): Promise<webview.WebDownloadItem> {
    const data = await this.lib.read('resume-' + row.id);
    if (!data || data.length > 90000) { throw new Error('invalid checkpoint'); }
    const item = webview.WebDownloadItem.deserialize(new util.Base64Helper().decodeSync(data));
    const path = item.getFullPath();
    const count = item.getReceivedBytes();
    if (item.getUrl() !== row.url || !canRetain(row.url) || /[?#]/.test(row.url) || item.getMethod() !== 'GET' ||
        (path !== this.path(row) && path !== this.path(row) + '.crdownload') || count <= 0 ||
        (row.total > 0 && count >= row.total) || (await fs.stat(path)).size < count) {
      throw new Error('missing or stale partial file');
    }
    return item;
  }

  async restore(row: Transfer): Promise<void> {
    if (row.hls) {
      if (row.checkpoint && this.rows.includes(row)) { await this.runHls(row); }
      return;
    }
    if (!this.manager) { this.warn('请先打开一个网页再尝试续传'); return; }
    if (!row.checkpoint || this.jobs.has(row.id) || this.restoring.has(row.id)) { return; }
    this.restoring.add(row.id);
    try {
      const item = await this.resumeItem(row);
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
      const incomplete = result === '已完成' && row.total > 0 && row.received < row.total;
      if (incomplete) { result = '失败'; }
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
          const error = incomplete ? webview.WebDownloadErrorCode.SERVER_CONTENT_LENGTH_MISMATCH : item.getLastErrorCode();
          if (!this.retry(row, error)) {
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

  cancelRetry(item: Transfer): void {
    const row = this.rows.find((entry: Transfer) => entry.id === item.id);
    if (!row || row.status !== '等待重试' || this.restoring.has(row.id)) { return; }
    this.attempts.delete(row.id);
    this.destinations.delete(row.id);
    row.status = '已中断';
    this.refresh(true);
  }

  control(row: Transfer, cancel: boolean): void {
    const hls = this.hlsJobs.get(row.id);
    if (hls) {
      if (hls.finishing || hls.cancelled) { return; }
      if (cancel) {
        hls.cancel();
        row.status = '正在取消';
        this.refresh(false);
      } else {
        const pause = row.status !== '已暂停';
        hls.pause(pause);
        row.status = pause ? '已暂停' : '下载中';
        this.refresh(true);
      }
      return;
    }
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
      if (running(row) || this.hlsJobs.has(row.id) || this.restoring.has(row.id) || !ids.includes(row.id)) { continue; }
      if (row.id === this.converting) {
        this.warn('已保留正在生成 MP4 的源文件和记录');
        continue;
      }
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
      if (row.hls) { this.discardHls(row); }
      else { this.forget(row); }
      this.destinations.delete(row.id);
      removed.add(row.id);
    }
    this.rows = this.rows.filter((row: Transfer) => !removed.has(row.id));
    this.refresh(true);
  }
}

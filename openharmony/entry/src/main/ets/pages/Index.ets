import { webview } from '@kit.ArkWeb';
import { KeyCode } from '@kit.InputKit';
import { KeyboardAvoidMode, LengthMetrics, promptAction } from '@kit.ArkUI';
import { image } from '@kit.ImageKit';
import { preferences } from '@kit.ArkData';
import { bundleManager, ConfigurationConstant, common } from '@kit.AbilityKit';
import { AccessRequest, mediaAccess, systemAllows } from '../model/WebsiteAccess';
import { pasteboard } from '@kit.BasicServicesKit';
import { util, taskpool } from '@kit.ArkTS';
import { picker } from '@kit.CoreFileKit';
import { GUIDE, LAKE, ENGINES, destination, suggestionKey, displayAddress, isLocalPage, isWebUrl, originOf, canRetain } from '../model/Address';
import { parseSettings, Options, RestoredSettings } from '../model/Settings';
import { checkDue, PROJECT_URL, readUpdateRecord, releasePage, UpdateRecord } from '../model/UpdateFeed';
import { githubRelease } from '../model/UpdateCheck';
import { Library, Link, Copy, Article, Session, matches, restoreLink, validLink,
  readSelectedText, saveFile, stamp } from '../model/Library';
import { Archive, extract, decodeResult, collectionSite, directoryOf } from '../model/Archive';
import { Downloads, sizeText, safeName } from '../model/Downloads';
import { isHls } from '../model/Hls';
import { Transfer, running, TYPES, SORTS, STATES, DownloadFilter, readFilter, filterTasks, fileType } from '../model/TransferRows';
import { filteredIds } from '../model/FilterWorker';
import { Reader, MediaPlayer, Translator } from './Tools';
import { NativePlayer } from './NativePlayer';
import { SiteScript, SCRIPT_COUNT, SCRIPT_LENGTH, scriptSite, readSiteScripts, pageScript } from '../model/SiteScripts';
import { defaultShortcuts, StartOptions, Shortcut, readStart, validSearch, SiteRule, readSites, cleanLink } from '../model/Personal';
import { savePdf, selectWallpaper } from '../model/Export';
import { Playback, playbackKey } from '../model/Playback';
import { Practice } from './Practice';
import { Recent, recentInputs, readInputs, cutoff, RANGES } from '../model/History';
import { Previews, Picture, picture } from '../model/Previews';
import { RequestFilter, ParsedRules } from '../model/Filters';
import { readDomains, readOptions, writeOptions, readBooks, writeBooksText } from '../model/BackupWorker';

const INK: Resource = $r('app.color.ink');
const MUTED: Resource = $r('app.color.muted');
const PAPER: Resource = $r('app.color.paper');
const CARD: Resource = $r('app.color.card');
const FIELD: Resource = $r('app.color.field');
const CHOSEN: Resource = $r('app.color.chosen');
const ACCENT: Resource = $r('app.color.accent');
const LIMIT: number = 12;
const DESKTOP: string = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36';

interface Layout {
  grid: boolean;
  auto: boolean;
  menu: number[];
}

interface HistoryStep {
  index: number;
  title: string;
  address: string;
  current: boolean;
}

interface MediaLink {
  url: string;
  height: number;
  duration: number;
  media: boolean;
}

const ORDER: number[] = [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23];

@Observed
class Page {
  readonly id: number;
  readonly controller: webview.WebviewController = new webview.WebviewController();
  address: string = '';
  title: string = '';
  home: boolean = true;
  ready: boolean = false;
  forward: boolean = false;
  progress: number = 100;
  failed: boolean = false;

  readonly incognito: boolean;
  initial: string | Resource = 'about:blank';
  pending: string = '';
  opened: number = Date.now();
  parent: number = 0;
  popup: boolean = false;
  accessingMedia: boolean = false;
  nativeFilter: boolean = false;
  blocked: number = 0;
  locationSerial: number = 0;
  active: boolean = false;
  desktop: boolean = false;
  defaultUA: string = '';
  sniffing: boolean = false;
  media: MediaLink[] = [];
  selected: string = '';
  delegate?: webview.WebDownloadDelegate;
  handler?: ControllerHandler;
  generation: number = 0;
  ranScript: boolean = false;
  offlineId: string = '';
  revision: string = '';
  packId: string = '';
  trail: string[] = [];
  step: number = -1;
  copy?: Article;
  offset: number = 0;
  reading: number = 0;
  preview: string = '';
  keepActive: boolean = false;
  live: boolean = true;

  constructor(id: number, incognito: boolean = false) {
    this.incognito = incognito;
    this.id = id;
  }

  prepare(url: string): void {
    this.address = url;
    this.home = !url;
    this.initial = url === GUIDE ? $rawfile('coast.html') :
      (url === LAKE ? $rawfile('lake.html') : (url || 'about:blank'));
  }

  hasPreviousPage(): boolean {
    // ArkWeb counts the empty document used to attach the controller as a history entry.
    try {
      const history = this.controller.getBackForwardEntries();
      return history.currentIndex > 0 && history.getItemAtIndex(history.currentIndex - 1).historyUrl !== 'about:blank';
    } catch {
      return false;
    }
  }

  updateHistory(): void {
    try {
      this.forward = this.controller.accessForward();
    } catch {
      this.forward = false;
    }
  }

  canGoForward(): boolean {
    if (this.offlineId && !this.home) {
      return this.step + 1 < this.trail.length;
    }
    return this.home ? !!this.address : this.forward;
  }
}

@Component
struct ToolButton {
  @Prop icon: Resource;
  @Prop label: string;
  @Prop wide: boolean;
  @Prop available: boolean = true;
  @Prop dark: boolean = false;
  hold?: () => void;
  action: () => void = () => {};

  build() {
    Button({ type: ButtonType.Normal }) {
      Image(this.icon).invert(this.dark ? 0.9 : 0).width(23).height(23)
    }.width(this.wide ? 48 : 38).height(44).borderRadius(12).backgroundColor(Color.Transparent)
    .enabled(this.available).opacity(this.available ? 1 : 0.38)
    .accessibilityText(this.label).gesture(GestureGroup(GestureMode.Exclusive,
      LongPressGesture().onAction(() => { if (this.hold) { this.hold(); } else { this.action(); } }),
      TapGesture().onAction(() => this.action())))
  }
}


@Component
struct SitePicture {
  @Prop url: string;
  @Prop bookmark: boolean;
  store?: Previews;
  @State private value?: Picture = undefined;
  private token: number = 0;

  private async refresh(): Promise<void> {
    const token = ++this.token;
    if (!this.store) { return; }
    const picture = await this.store.get(this.url, this.bookmark).catch(() => undefined);
    if (token === this.token) { this.value = picture; }
  }

  aboutToAppear(): void { this.refresh(); }

  aboutToDisappear(): void { this.token++; }

  build() {
    Stack({ alignContent: Alignment.BottomEnd }) {
      if (this.value?.thumbnail) {
        Image(this.value.thumbnail).width(76).height(48).objectFit(ImageFit.Cover).borderRadius(8)
      } else {
        Text((originOf(this.url).split('//')[1] || '简').replace(/^www\./, '').slice(0, 1).toUpperCase())
          .width(76).height(48).textAlign(TextAlign.Center).fontSize(20).fontColor(ACCENT)
          .backgroundColor(FIELD).borderRadius(8)
      }
      if (this.value?.icon) {
        Image(this.value.icon).width(20).height(20).objectFit(ImageFit.Contain).padding(2)
          .backgroundColor(Color.White).borderRadius(6).margin(2)
      }
    }.width(76).height(48).clip(true)
  }
}

@Entry
@Component
struct Index {
  @State private current: Page = new Page(1);
  @StorageLink('jianIncoming') @Watch('acceptLink') incoming: string = '';
  @State private pages: Page[] = [];
  @State private panel: string = '';
  @State private busy: boolean = true;
  @State private editing: boolean = false;
  @State private draft: string = '';
  @State private suggestions: Link[] = [];
  @State private favorites: Link[] = [];
  @State private visits: Link[] = [];
  @State private inputs: Recent[] = [];
  @State private pictureVersion: number = 0;
  @State private clearing: boolean = false;
  private clearFrom: string = '';
  @State private closed: Link[] = [];
  @State private settings: Options = new Options();
  @State private start: StartOptions = new StartOptions();
  @State private sites: SiteRule[] = [];
  @State private appVersion: string = '';
  private appCode: number = 0;
  @State private updateRecord: UpdateRecord | undefined = undefined;
  @State private checkingUpdate: boolean = false;
  @State private updateFailed: boolean = false;
  private updateTimer: number = -1;
  private lastAttempt: number = 0;
  @State private siteScripts: SiteScript[] = [];
  @State private scriptOrigin: string = '';
  @State private scriptDraft: string = '';
  private scriptFrom: string = '';
  private writingScript: boolean = false;
  @State private startDraft: string = '';
  @State private searchDraft: string = '';
  @State private shortcutIndex: number = -1;
  @State private shortcutTitle: string = '';
  @State private shortcutUrl: string = '';
  @State private wallpaper: string = '';
  @State private wide: boolean = false;
  @State private compact: boolean = false;
  @State private privateList: boolean = false;
  @State private tabHistory: HistoryStep[] = [];
  @State private previewTick: number = 0;
  @State private query: string = '';
  @State private searchingList: boolean = false;
  private previousAvoidMode?: KeyboardAvoidMode;
  @State private group: string = '';
  @State private editURL: string = '';
  @State private originalURL: string = '';
  @State private bookSort: number = 0;
  @State private historySite: string = '';
  @State private editTitle: string = '';
  @State private editFolder: string = '';
  @State private finding: boolean = false;
  @State private count: string = '';
  @State private collecting: number = 0;
  @State private pack: string = '';
  @State private copies: Copy[] = [];
  @State private article: Article | undefined = undefined;
  @State private packId: string = '';
  @State private packName: string = '';
  @State private collectX: number = 12;
  @State private collectY: number = 12;
  @State private directory: string = '';
  @State private rename: string = '';
  @State private recentFirst: boolean = false;
  @State private translation: string = '';
  private tasks: Transfer[] = [];
  @State private taskRows: Transfer[] = [];
  private filterGroup: string = '';
  private filterRevision: number = 0;
  private filtering: boolean = false;
  @State private taskSort: number = 0;
  @State private taskType: number = 0;
  @State private downloadDir: string = '';
  @State private mp4Source: string = '';
  @State private renamingTask: string = '';
  @State private checked: string[] = [];
  @State private video: string = '';
  private playback: Playback = new Playback();
  private videoKey: string = '';
  private videoFrom: string = '';
  @State private videoExpanded: boolean = false;
  @State private videoPip: boolean = false;
  @State private videoLegacy: boolean = false;
  private videoStart: number = 0;
  @State private fullscreen: boolean = false;
  @State private chromeHidden: boolean = false;
  @State private blocked: number = 0;
  @State private customDomains: number = 0;
  private filter: RequestFilter = new RequestFilter();
  @State private floating: number = 0;
  @State private floatX: number = 12;
  @State private floatY: number = 12;
  @State private viewWidth: number = 360;
  @State private viewHeight: number = 600;
  @State private safety: boolean = false;
  @State private tabSort: boolean = true;
  @State private layoutGrid: boolean = false;
  @State private menuOrder: number[] = ORDER.slice();
  @State private dragItem: number = -1;
  @State private trayExpanded: boolean = false;
  @State private trayDelta: number = 0;
  @State private swipeToward: number = 0;
  @State private swipeDistance: number = 0;
  @State private menuDelta: number = 0;
  private tabScroll: Scroller = new Scroller();
  private scrollTimer: number = -1;
  private saveQueued: boolean = false;
  private trayIndex: number = 0;
  private privateIndex: number = 0;
  private lastShortcut: number = 0;
  @State private menuPage: number = 0;
  private originX: number = 0;
  private originY: number = 0;
  private fsHandler?: FullScreenExitHandler;
  private nextId: number = 2;
  private lib: Library = new Library();
  private previews: Previews = new Previews(this.lib);
  private pictureTimer: number = -1;
  private shelf: Archive = new Archive();
  private extraction: string = '';
  private mediaScript: string = '';
  private input: TextInputController = new TextInputController();
  private selectedNormal: number = 1;
  private inForeground: boolean = true;
  private savingBook: boolean = false;
  private printing: boolean = false;
  private askingAccess: boolean = false;
  private selectionId: TextMenuItemId = TextMenuItemId.of('jian_translate');
  private downloads: Downloads = new Downloads(this.lib,
    (rows: Transfer[]) => { this.tasks = rows; this.refreshTaskRows(); }, (message: string) => this.toast(message),
    (message: string, yes: () => void, no: () => void) => this.confirm(message, yes, no));
  private selection: EditMenuOptions = {
    onCreateMenu: (items: TextMenuItem[]): TextMenuItem[] => {
      const translate: TextMenuItem = { id: this.selectionId, content: '翻译' };
      return [translate, ...items.filter((item: TextMenuItem) => !item.id.equals(TextMenuItemId.TRANSLATE))];
    },
    onMenuItemClick: (item: TextMenuItem, range: TextRange): boolean => {
      if (!item.id.equals(this.selectionId)) {
        return false;
      }
      this.openTranslation();
      return true;
    }
  };

  aboutToAppear(): void {
    this.initialize().catch(() => {
      this.toast('无法初始化本地资料');
      this.lib.dir = '';
      this.current.active = true;
      this.pages = [this.current];
      this.busy = false;
    });
  }

  private async initialize(): Promise<void> {
    try {
      const info = bundleManager.getBundleInfoForSelfSync(bundleManager.BundleFlag.GET_BUNDLE_INFO_DEFAULT);
      this.appVersion = info.versionName;
      this.appCode = info.versionCode;
    } catch {}
    const ctx = this.getUIContext().getHostContext();
    if (!ctx) {
      throw new Error('context');
    }
    this.lib.dir = ctx.filesDir;
    this.downloads.onDirectory = (name: string) => { this.downloadDir = name; };
    this.downloads.chooseDestination = () => this.settings.chooseDownload;
    this.downloads.allow = (controller: webview.WebviewController) => {
      if (this.current.incognito || !this.inForeground) { return false; }
      const floating = this.pages.find((entry: Page) => entry.id === this.floating);
      if (floating?.controller === controller && !this.panel) { this.expandFloat(); }
      return this.current.controller === controller && !this.current.offlineId;
    };
    this.extraction = util.TextDecoder.create('utf-8').decodeToString(
      ctx.resourceManager.getRawFileContentSync('extract.js'));
    this.mediaScript = util.TextDecoder.create('utf-8').decodeToString(
      ctx.resourceManager.getRawFileContentSync('media.js'));
    try {
      const raw = await this.lib.read('settings');
      if (raw) {
        this.settings = parseSettings(raw);
      }
    } catch {
      this.lib.lock('settings');
      this.toast('设置异常，已使用临时默认值');
    }
    try {
      const stored = await this.lib.read('start');
      if (stored) { this.start = readStart(stored); }
    } catch {
      this.lib.lock('start');
      this.toast('首页设置读取失败，已保留原件');
    }
    try {
      this.sites = readSites(await this.lib.read('sites') || '[]');
    } catch {
      this.lib.lock('sites');
      this.settings.systemFill = false;
      this.toast('站点设置读取失败，已保留原件');
    }
    try {
      this.siteScripts = readSiteScripts(await this.lib.read('site-scripts') || '[]');
    } catch {
      this.lib.lock('site-scripts');
      this.toast('用户脚本读取失败，已保留原件');
    }
    try {
      if (this.start.background === 3) { this.wallpaper = await this.lib.read('wallpaper'); }
    } catch { this.toast('无法读取首页背景'); }
    try {
      const raw = await this.lib.read('filter');
      if (raw) {
        const list = await taskpool.execute(readDomains, raw) as ParsedRules;
        if (list.skipped) { throw new Error('invalid list'); }
        this.filter.replace(list.domains);
        this.customDomains = list.domains.length;
      }
    } catch { this.toast('自定义过滤规则读取失败，已使用内置规则'); }
    this.applyTheme();
    try { webview.WebCookieManager.putAcceptThirdPartyCookieEnabled(false); } catch {}
    try {
      const layout = await this.lib.read('layout');
      if (layout) {
        const saved = JSON.parse(layout) as Layout;
        if (Array.isArray(saved.menu) && saved.menu.length === ORDER.length &&
          ORDER.every((id: number) => saved.menu.includes(id))) {
          this.menuOrder = saved.menu;
          this.tabSort = saved.auto === true;
          this.layoutGrid = saved.grid === true;
        }
      }
    } catch { this.toast('已使用默认菜单布局'); }
    try {
      const raw = await this.lib.read('bookmarks');
      const data = raw || preferences.getPreferencesSync(ctx, { name: 'jian_bookmarks' }).getSync('links', '[]') as string;
      const links = JSON.parse(data) as Link[];
      if (!Array.isArray(links) || !links.every(validLink)) {
        throw new Error('invalid bookmarks');
      }
      this.favorites = links;
      try { await this.previews.load(this.favorites); }
      catch { this.toast('书签预览暂不可用'); }
    } catch {
      this.lib.lock('bookmarks');
      this.toast('书签读取失败，已保护原文件');
    }
    try { this.inputs = readInputs(await this.lib.read('inputs')); }
    catch { this.lib.lock('inputs'); this.toast('最近输入读取失败'); }
    try {
      const visits = JSON.parse(await this.lib.read('visits') || '[]') as Link[];
      if (!Array.isArray(visits) || !visits.every(validLink)) {
        throw new Error('invalid history');
      }
      this.visits = visits.filter((item: Link) => canRetain(item.url)).slice(0, 500);
    } catch {
      this.lib.lock('visits');
      this.toast('历史记录读取失败');
    }
    try {
      await this.shelf.load(this.lib);
      this.copies = this.shelf.items.slice();
    } catch {
      this.lib.lock('shelf');
      this.toast('离线目录异常，已保护原文件');
    }
    try {
      const filter = readFilter(await this.lib.read('download-filter') || '{}');
      this.taskType = filter.type;
      this.taskSort = filter.sort;
      this.filterGroup = filter.group;
    } catch { this.toast('已恢复默认下载筛选'); }
    try {
      await this.downloads.load();
    } catch {
      this.lib.lock('downloads');
      this.toast('下载记录读取失败');
    }
    try { await this.playback.load(this.lib); } catch { this.toast('播放进度读取失败'); }
    if (this.settings.restore) {
      try {
        const saved = await this.lib.read('session');
        if (saved) {
          const state = JSON.parse(saved) as Session;
          const tabs = state.tabs.filter(restoreLink).slice(0, LIMIT);
          if (tabs.length) {
            this.pages = tabs.map((item: Link) => {
              const page = new Page(this.nextId++);
              if (item.offlineId) {
                const copy = this.copies.find((entry: Copy) => entry.id === item.offlineId && entry.url === item.url);
                if (copy) {
                  this.bindCopy(page, copy);
                }
              } else {
                page.prepare(item.url);
                page.title = item.title;
              }
              page.opened = item.time || page.id;
              return page;
            });
            this.pages.forEach((page: Page, index: number) => {
              const link = tabs[index];
              const parent = link.parentIndex ?? -1;
              if (parent >= 0 && parent !== index && this.pages[parent]) { page.parent = this.pages[parent].id; }
              page.keepActive = link.keepActive === true && !!page.address && !page.offlineId;
              if (page.keepActive) { page.active = true; }
              const trail = link.trail;
              const step = link.step ?? -1;
              if (!page.offlineId || !Array.isArray(trail) || trail.length > 100 || !Number.isInteger(step) ||
                trail[step] !== page.offlineId) { return; }
              const savedIds = new Set<string>(this.copies.filter((row: Copy) => row.packId === page.packId).map((row: Copy) => row.id));
              page.step = trail.slice(0, step + 1).filter((id: string) => savedIds.has(id)).length - 1;
              page.trail = trail.filter((id: string) => savedIds.has(id));
            });
            this.current = this.pages[state.selected] || this.pages[0];
          }
        }
      } catch {
        this.toast('上次的标签无法恢复');
      }
    }
    if (!this.pages.length && this.start.mode === 2 && !this.incoming) {
      this.current.prepare(this.start.address);
    }
    this.selectedNormal = this.current.id;
    this.current.active = !this.current.offlineId;
    if (this.current.offlineId) {
      await this.loadCopy(this.current);
    }
    if (!this.pages.length) {
      this.pages = [this.current];
    }
    try {
      this.updateRecord = readUpdateRecord(await this.lib.read('update-check'), this.appCode);
    } catch { /* A missing cache does not affect browsing. */ }
    this.busy = false;
    this.acceptLink();
    this.scheduleUpdateCheck();
  }

  private hasUpdate(): boolean {
    return !!this.updateRecord && this.updateRecord.release.versionCode > this.appCode;
  }

  private scheduleUpdateCheck(): void {
    clearTimeout(this.updateTimer);
    if (this.busy || !this.inForeground || !this.settings.autoUpdateCheck || this.current.incognito ||
      this.safety || !this.appCode || this.checkingUpdate) { return; }
    const now = Date.now();
    const delay = this.updateRecord && !checkDue(this.updateRecord, now) ?
      this.updateRecord.checkedAt + 86400000 - now : 0;
    const retry = this.lastAttempt <= now ? this.lastAttempt + 3600000 - now : 0;
    this.updateTimer = setTimeout(() => this.checkUpdate(false), Math.max(1800, delay, retry));
  }

  private async checkUpdate(manual: boolean): Promise<void> {
    if (this.checkingUpdate || this.busy || !this.inForeground || this.current.incognito || !this.appCode) { return; }
    const now = Date.now();
    if (!manual && (this.safety || !this.settings.autoUpdateCheck || !checkDue(this.updateRecord, now) ||
      (now >= this.lastAttempt && now - this.lastAttempt < 3600000))) { return; }
    clearTimeout(this.updateTimer);
    this.lastAttempt = now;
    this.checkingUpdate = true;
    this.updateFailed = false;
    try {
      const release = await githubRelease();
      if (!manual && (!this.settings.autoUpdateCheck || this.safety || this.current.incognito)) { return; }
      const record: UpdateRecord = { checkedAt: Date.now(), installedCode: this.appCode, release: release };
      this.updateRecord = record;
      this.lib.write('update-check', JSON.stringify(record)).catch(() => {});
      if (this.inForeground && !this.current.incognito && this.hasUpdate()) {
        this.toast('发现鸿蒙版 ' + release.versionName + '，请在菜单中查看');
      } else if (manual && this.panel === '关于与使用指南' && this.inForeground) {
        this.toast('当前已是最新版本');
      }
    } catch {
      this.updateFailed = true;
    } finally {
      this.checkingUpdate = false;
      this.scheduleUpdateCheck();
    }
  }

  private updateLabel(): string {
    if (!this.appCode) { return '无法读取当前版本'; }
    if (this.checkingUpdate) { return '正在从 GitHub 检查更新…'; }
    if (this.updateFailed) { return '未能读取 GitHub 更新清单，请稍后重试'; }
    if (!this.updateRecord) { return '从 GitHub 获取鸿蒙版更新'; }
    const date = new Date(this.updateRecord.checkedAt);
    const time = (date.getMonth() + 1) + '月' + date.getDate() + '日 ' +
      date.getHours().toString().padStart(2, '0') + ':' + date.getMinutes().toString().padStart(2, '0');
    return (this.hasUpdate() ? '发现新版本 ' + this.updateRecord.release.versionName : '已是最新版本') + '  ·  ' + time + ' 检查';
  }

  private viewRelease(): void {
    const url = this.hasUpdate() && this.updateRecord ? this.updateRecord.release.releaseUrl : releasePage(this.appVersion);
    if (this.pages.length < LIMIT) { this.newPage(false, url); }
    else { this.confirm('标签已满，在当前标签打开 GitHub 发布页？', () => this.visit(url)); }
  }

  private acceptLink(): void {
    if (this.busy || !this.incoming || !this.inForeground) { return; }
    const uri = this.incoming;
    this.incoming = '';
    if (!isWebUrl(uri) || uri.length > 4096) { return; }
    if (this.current.incognito || this.safety) {
      this.confirm('在新普通标签打开外部链接？\n' + originOf(uri), () => this.newPage(false, uri));
    } else if (this.current.home && !this.current.address && !this.panel && !this.editing) {
      this.visit(uri);
    } else {
      this.newPage(false, uri);
    }
  }

  private applyTheme(): void {
    try {
      this.getUIContext().getHostContext()?.getApplicationContext().setColorMode(this.settings.dark ?
        ConfigurationConstant.ColorMode.COLOR_MODE_DARK : ConfigurationConstant.ColorMode.COLOR_MODE_LIGHT);
    } catch {}
  }

  private saveSettings(): void {
    this.put('settings', JSON.stringify(this.settings));
  }

  private put(key: string, data: string): void {
    this.lib.write(key, data).catch(() => this.toast('本地保存失败，请检查存储空间'));
  }

  private saveTabs(): void {
    if (this.busy || this.saveQueued) { return; }
    // A single gesture can close several tabs and activate a replacement.
    this.saveQueued = true;
    Promise.resolve().then(() => {
      this.saveQueued = false;
      this.writeSession();
    });
  }

  private writeSession(): void {
    const normal = this.pages.filter((tab: Page) => !tab.incognito);
    const tabs = normal.map((tab: Page) => {
      const keep = !tab.home && (isLocalPage(tab.address) || canRetain(tab.address));
      const link: Link = { title: keep ? tab.title : '', url: keep ? tab.address : '',
        offlineId: keep ? tab.offlineId : '', time: tab.opened, keepActive: keep && tab.keepActive,
        parentIndex: normal.findIndex((p: Page) => p.id === tab.parent),
        trail: keep && tab.offlineId ? tab.trail.slice(-100) : [], step: tab.step };
      return link;
    });
    const state: Session = { tabs: this.settings.restore ? tabs : [],
      selected: Math.max(0, normal.findIndex((tab: Page) => tab.id === this.selectedNormal)) };
    this.put('session', JSON.stringify(state));
  }

  onPageHide(): void {
    this.inForeground = false;
    clearTimeout(this.updateTimer);
    clearTimeout(this.pictureTimer);
    this.previews.trim(1024 * 1024);
    this.pages.forEach((page: Page) => this.stopCapture(page));
    this.resetSwipe();
    this.updateActivePages();
    this.saveTabs();
    this.remember();
  }

  onPageShow(): void {
    this.inForeground = true;
    this.updateActivePages();
    this.acceptLink();
    this.queuePicture(this.current);
    this.scheduleUpdateCheck();
  }

  private updateActivePages(): void {
    for (const page of this.pages) {
      if (!page.ready) { continue; }
      const visible = page.id === this.current.id || page.id === this.floating;
      const paired = !!page.popup || this.pages.some((p: Page) => p.popup && p.parent === page.id);
      const active = !page.home && !page.offlineId &&
        (this.inForeground && (visible || paired || !this.settings.backgroundSleep && !page.incognito) ||
          (page.keepActive && !page.incognito));
      if (page.live === active) { continue; }
      try {
        if (active) { page.controller.onActive(); } else { page.controller.onInactive(); }
        page.live = active;
      } catch {}
    }
  }

  private queuePicture(tab: Page): void {
    if (tab.id !== this.current.id) { return; }
    clearTimeout(this.pictureTimer);
    if (!this.inForeground || tab.preview || !this.webReady() || tab.progress < 100 || tab.incognito ||
      !this.settings.history || !canRetain(tab.address) || !this.allowScripts(tab)) { return; }
    const address = tab.address;
    const version = tab.generation;
    const epoch = this.previews.generation;
    this.pictureTimer = setTimeout(() => this.capturePicture(tab, address, version, epoch), 1200);
  }

  private async capturePicture(tab: Page, address: string, version: number, epoch: number,
    retry: boolean = true): Promise<void> {
    const ready = (): boolean => this.inForeground && !this.safety && !tab.incognito && this.settings.history &&
      this.current.id === tab.id && this.webReady() && tab.address === address && tab.progress === 100 &&
      version === tab.generation && epoch === this.previews.generation && this.allowScripts(tab);
    if (!ready() || !canRetain(address) || (this.panel && this.panel !== '标签页')) { return; }
    try {
      // Never save a bitmap from a page with a sign-in field or a form being edited.
      const result = await tab.controller.runJavaScript(
        "!!document.body && !document.querySelector('input[type=password],input[autocomplete^=cc-],textarea:focus,input:focus,[contenteditable=true]:focus') && !Array.from(document.querySelectorAll('input:not([type=hidden]):not([type=submit]):not([type=button]),textarea')).some(e=>e.value && e.value!==e.defaultValue)");
      if (decodeResult(result) !== 'true' || !ready() || tab.controller.getUrl() !== address) { return; }
      // The compositor can reject the first request without invoking its callback.
      let expired = false;
      let captured = false;
      if (retry) {
        setTimeout(() => {
          if (captured || !ready()) { return; }
          expired = true;
          this.capturePicture(tab, address, version, epoch, false);
        }, 1800);
      }
      tab.controller.webPageSnapshot({ size: { width: 300, height: 172 } }, async (error, result) => {
        const map = result?.imagePixelMap;
        if (!map) { return; }
        try {
          if (expired || error || !result.status || !ready() || tab.controller.getUrl() !== address) { return; }
          let icon: image.PixelMap | undefined = undefined;
          try { icon = tab.controller.getFavicon(); } catch {}
          const value = await picture(map, icon);
          if (expired || !ready() || !value.thumbnail || tab.controller.getUrl() !== address) { return; }
          captured = true;
          // Share the checked, compressed image with the tab tray. Never retain a native PixelMap.
          tab.preview = value.thumbnail;
          if (this.panel === '标签页') { this.previewTick++; }
          this.previews.remember(address, value);
          if (this.favorites.some((item: Link) => item.url === address)) { await this.previews.save(address); }
          this.pictureVersion++;
        } catch { /* A page can disappear during capture. */ }
        finally { await map.release().catch(() => {}); }
      });
    } catch { /* Browsing continues if this device cannot provide a snapshot. */ }
  }

  private showTabHistory(): void {
    const page = this.current;
    try {
      const history = page.controller.getBackForwardEntries();
      const items: HistoryStep[] = [];
      for (let index = history.size - 1; index >= 0 && items.length < 100; index--) {
        const entry = history.getItemAtIndex(index);
        if (isLocalPage(entry.historyUrl) || isWebUrl(entry.historyUrl)) {
          items.push({ index: index, title: entry.title || displayAddress(entry.historyUrl),
            address: entry.historyUrl, current: index === history.currentIndex });
        }
      }
      if (!items.length) { this.toast('当前标签没有历史'); return; }
      this.tabHistory = items;
      this.open('当前标签的历史');
    } catch { this.toast('暂时无法读取当前标签的历史'); }
  }

  private jumpTo(entry: HistoryStep): void {
    try {
      const history = this.current.controller.getBackForwardEntries();
      if (history.getItemAtIndex(entry.index).historyUrl !== entry.address) {
        this.showTabHistory();
        return;
      }
      this.open('');
      const delta = entry.index - history.currentIndex;
      if (delta && this.current.controller.accessStep(delta)) { this.current.controller.backOrForward(delta); }
    } catch { this.toast('网页已经变化，请重新选择'); }
  }

  private contextMenu(tab: Page, event: OnContextMenuShowEvent): boolean {
    if (!event || tab.id !== this.current.id || this.panel || !this.webReady()) { return false; }
    const param = event.param;
    if (param.isEditable() || param.getSelectionText()) { return false; }
    const url = param.getLinkUrl();
    const source = param.getSourceUrl();
    const link = isWebUrl(url) ? url : (isWebUrl(source) ? source : '');
    if (!link) { return false; }
    event.result.closeContextMenu();
    const labels = ['新标签打开', '后台打开', '复制网址'];
    if (!tab.incognito) { labels.push('下载链接'); }
    if (isWebUrl(source) && source !== link) { labels.push('打开图片'); }
    const generation = tab.generation;
    this.choose(originOf(link), labels, (index: number) => {
      if (tab.id !== this.current.id || generation !== tab.generation) { return; }
      if (index < 2) { this.newPage(tab.incognito, link, index === 1); }
      else if (index === 2) { this.copyLink(link); }
      else if (labels[index] === '下载链接') { this.download(link); }
      else { this.newPage(tab.incognito, source); }
    });
    return true;
  }

  private confirm(message: string, yes: () => void, no: () => void = () => {}): void {
    try {
      this.getUIContext().getPromptAction().showDialog({ message: message, buttons: [
        { text: '取消', color: '#74869A' }, { text: '确定', color: '#3579BA' }
      ] }).then((result) => {
        if (result.index === 1) {
          yes();
        } else {
          no();
        }
      }).catch(() => no());
    } catch {
      no();
    }
  }

  private choose(title: string, labels: string[], select: (index: number) => void): void {
    if (labels.length < 1 || labels.length > 6) { return; }
    const buttons = labels.map((label: string): promptAction.Button => {
      return { text: label, color: '#3579BA' };
    }) as [promptAction.Button, promptAction.Button?, promptAction.Button?, promptAction.Button?,
      promptAction.Button?, promptAction.Button?];
    this.getUIContext().getPromptAction().showActionMenu({ title: title, buttons: buttons })
      .then((choice) => { if (choice.index >= 0 && choice.index < labels.length) { select(choice.index); } })
      .catch(() => {});
  }

  private engineName(): string {
    return this.start.customSearch ? '自定义' : ENGINES[this.settings.engine];
  }

  private chooseEngine(): void {
    const options = ['常用搜索引擎', '更多搜索引擎', this.start.search ? '使用自定义' : '添加自定义'];
    if (this.start.search) { options.push('修改自定义搜索'); }
    this.choose('当前使用' + this.engineName(), options, (index: number) => {
      if (index < 2) {
        const offset = index * 6;
        this.choose('选择搜索引擎', ENGINES.slice(offset, offset + 6), (choice: number) => {
          this.settings.engine = offset + choice;
          this.start.customSearch = false;
          this.saveStart();
          this.saveSettings();
        });
      } else if (index === 2 && this.start.search) {
        this.start.customSearch = true;
        this.saveStart();
      } else { this.open('自定义搜索'); }
    });
  }

  private saveStart(): void {
    this.put('start', JSON.stringify(this.start));
  }

  private editShortcut(index: number, link: string = '', title: string = ''): void {
    this.shortcutIndex = index;
    const item = this.start.shortcuts[index];
    this.shortcutTitle = (item ? item.title : title).slice(0, 32);
    this.shortcutUrl = item ? item.url : link;
    this.open('编辑快捷方式');
  }

  private saveShortcut(): void {
    const url = this.shortcutUrl.trim();
    const title = this.shortcutTitle.trim() || originOf(url).split('/')[2]?.slice(0, 32) || '';
    if (!canRetain(url) || !title) { this.toast('请填写普通网页的完整网址'); return; }
    const list = this.start.shortcuts.slice();
    if (list.some((item: Shortcut, i: number) => i !== this.shortcutIndex && item.url === url)) {
      this.toast('首页已有这个网址');
      return;
    }
    const entry: Shortcut = { title: title, url: url };
    if (this.shortcutIndex >= 0) { list[this.shortcutIndex] = entry; }
    else if (list.length < 12) { list.push(entry); }
    else { this.toast('首页最多放 12 个快捷方式'); return; }
    this.start.shortcuts = list;
    this.saveStart();
    this.open('首页设置');
  }

  private shortcutOptions(index: number): void {
    const values = this.start.shortcuts.slice();
    const item = values[index];
    if (!item) { return; }
    this.choose(item.title, ['新标签打开', '编辑', '移到最前', '从首页移除'], (choice: number) => {
      if (choice === 0) { this.newPage(false, item.url); return; }
      if (choice === 1) { this.editShortcut(index); return; }
      values.splice(index, 1);
      if (choice === 2) { values.unshift(item); }
      this.start.shortcuts = values;
      this.saveStart();
    });
  }

  private toast(message: string): void {
    try {
      this.getUIContext().getPromptAction().showToast({ message: message, duration: 1800 });
    } catch {
      console.warn('JianBrowser: could not display notification');
    }
  }

  private closeInput(): void {
    this.editing = false;
    this.suggestions = [];
    this.draft = '';
    this.input.stopEditing();
  }

  private isSaved(): boolean {
    return this.favorites.some((item: Link) => item.url === this.current.address);
  }


  private async writeBooks(links: Link[], message: string): Promise<boolean> {
    if (links.some((link: Link) => (link.folder || '').split(' / ').length > 32)) {
      this.toast('文件夹最多支持 32 层');
      return false;
    }
    if (this.savingBook) {
      this.toast('书签正在保存');
      return false;
    }
    this.savingBook = true;
    try {
      if (links.length > 5000 || !links.every(validLink)) { throw new Error('invalid bookmarks'); }
      await this.lib.write('bookmarks', JSON.stringify(links));
      const known = new Set<string>(this.favorites.map((entry: Link) => entry.url));
      const remaining = new Set<string>(links.map((entry: Link) => entry.url));
      const removed = this.favorites.some((entry: Link) => !remaining.has(entry.url));
      this.favorites = links;
      let complete = true;
      if (removed) { await this.previews.prune(links).catch(() => { complete = false; }); }
      if (this.settings.history && !this.current.incognito && !known.has(this.current.address) && this.isSaved()) {
        await this.previews.save(this.current.address).catch(() => { complete = false; });
      }
      this.pictureVersion++;
      this.toast(complete ? message : '书签已保存，预览未完全更新');
      return true;
    } catch {
      this.toast('未能保存，原书签已保留');
      return false;
    } finally {
      this.savingBook = false;
    }
  }

  private toggleFavorite(): void {
    const tab = this.current;
    if (tab.incognito || !isWebUrl(tab.address) || tab.failed || tab.home) {
      this.toast('请先在普通标签打开网页');
      return;
    }
    if (this.isSaved()) {
      this.editBook({ url: tab.address, title: tab.title });
      return;
    }
    this.originalURL = '';
    this.editTitle = tab.title.slice(0, 180) || tab.address;
    this.editURL = tab.address;
    this.editFolder = '';
    this.open('编辑书签');
  }

  private editBook(link: Link): void {
    const item = this.favorites.find((f: Link) => f.url === link.url);
    if (item) {
      this.originalURL = item.url;
      this.editTitle = item.title;
      this.editURL = item.url;
      this.editFolder = item.folder || '';
      this.open('编辑书签');
    }
  }

  private async saveBook(): Promise<void> {
    const url = this.editURL.trim();
    if (!isWebUrl(url) || url.length > 4096) {
      this.toast('请输入 HTTP 或 HTTPS 网页地址');
      return;
    }
    if (url !== this.originalURL && this.favorites.some((link: Link) => link.url === url)) {
      this.toast('该网址已经收藏');
      return;
    }
    const old = this.favorites.find((link: Link) => link.url === this.originalURL);
    const item: Link = { url: url, title: this.editTitle.trim() || url, folder: this.editFolder.trim(),
      pinned: old?.pinned || false };
    const result = old ? this.favorites.map((link: Link) => link.url === this.originalURL ? item : link) :
      [item, ...this.favorites];
    if (await this.writeBooks(result, old ? '书签已更新' : '已添加书签') && this.panel === '编辑书签') {
      this.open('书签');
    }
  }

  private async importBooks(native: boolean = false): Promise<void> {
    try {
      const raw = await readSelectedText(32);
      if (!raw) {
        return;
      }
      const source = this.favorites;
      const result = await taskpool.execute(readBooks, raw, native, native ? [] : source.slice()) as Link[];
      if (this.panel !== '书签' || this.current.incognito || source !== this.favorites) { return; }
      if (native) {
        const imported = result;
        this.choose('已验证 ' + imported.length + ' 条书签', ['合并并保留已有网址', '替换全部书签'], (index: number) => {
          if (index === 0) {
            const known = new Set<string>(this.favorites.map((item: Link) => item.url));
            const unique = imported.filter((link: Link) => !known.has(link.url));
            if (!unique.length) { this.toast('已有全部书签'); return; }
            this.writeBooks([...this.favorites, ...unique], '已合并 ' + unique.length + ' 条书签');
          } else {
            this.confirm('替换当前 ' + this.favorites.length + ' 条书签？现有书签及置顶信息会被替换。',
              () => this.writeBooks(imported, '已恢复书签'));
          }
        });
        return;
      }
      const additions = result;
      if (additions.length === 0) {
        this.toast('没有可新增的网页书签');
        return;
      }
      this.confirm('合并 ' + additions.length + ' 条书签？已有网址会保留。', () => {
        this.writeBooks([...this.favorites, ...additions], '已导入书签');
      });
    } catch {
      this.toast(native ? '备份不完整、地址无效或超过 32 MB，原书签已保留' : '请选择 32 MB 以内的 HTML 书签文件');
    }
  }

  private bookFiles(): void {
    this.choose('导入与导出', ['合并 HTML 书签', '导出 HTML', '导入简浏览器备份', '导出安卓版兼容备份'], (index: number) => {
      if (index === 0 || index === 2) { this.importBooks(index === 2); return; }
      if (!this.favorites.length) { this.toast('还没有书签'); return; }
      this.backupBooks(index === 3);
    });
  }

  private async backupBooks(native: boolean): Promise<void> {
    try {
      const text = await taskpool.execute(writeBooksText, this.favorites.slice(), native) as string;
      if (this.panel === '书签' && !this.current.incognito) {
        await this.exportFile(native ? 'jian-bookmarks.json' : 'jian-bookmarks.html', text);
      }
    } catch { this.toast('无法生成书签备份'); }
  }

  private async exportFile(name: string, source: string, plain: boolean = true): Promise<void> {
    try {
      if (plain ? await saveFile(name, source, true) : await this.downloads.exportDownload(name, source)) {
        this.toast('已保存到所选位置');
      }
    } catch {
      this.toast('无法导出，请检查文件和保存位置');
    }
  }

  private copy(value: string): void {
    try {
      pasteboard.getSystemPasteboard().setData(pasteboard.createData(pasteboard.MIMETYPE_TEXT_PLAIN, value))
        .then(() => this.toast('已复制')).catch(() => this.toast('复制失败'));
    } catch {
      this.toast('复制失败');
    }
  }

  private open(name: string): void {
    if (this.current.incognito && ['历史', '书签', '下载', '离线资料', '最近关闭', '收集网页', '首页设置', '编辑快捷方式', '站点设置', '用户脚本'].includes(name)) {
      this.toast('请切换到普通标签查看');
      return;
    }
    if (this.current.offlineId && name && !this.panel) {
      this.remember();
    }
    if (this.editing) {
      this.closeInput();
    }
    if (this.finding) {
      this.stopFind();
    }
    if (name === '首页设置') { this.startDraft = this.start.address; }
    if (name === '自定义搜索') { this.searchDraft = this.start.search; }
    if (name !== '用户脚本') { this.scriptDraft = ''; this.scriptOrigin = ''; }
    this.query = '';
    this.searchingList = false;
    this.group = name === '下载' ? this.filterGroup : '';
    this.directory = '';
    this.historySite = '';
    this.checked = [];
    this.renamingTask = '';
    this.menuPage = 0;
    this.menuDelta = 0;
    this.trayDelta = 0;
    this.resetSwipe();
    this.dragItem = -1;
    this.chromeHidden = false;
    if (name === '标签页') {
      this.privateList = this.current.incognito;
      this.restoreScroll();
    } else if (name !== '当前标签的历史') {
      this.tabHistory = [];
    }
    if (name !== '阅读') {
      this.article = undefined;
    }
    if (name !== '翻译') {
      this.translation = '';
    }
    if (name !== '播放') {
      this.video = '';
    }
    // Resize only searchable panels. A webpage keeps its own keyboard behaviour.
    const resize = ['标签页', '下载', '书签', '历史', '最近关闭', '离线资料'].includes(name);
    const ui = this.getUIContext();
    if (resize && this.previousAvoidMode === undefined) {
      this.previousAvoidMode = ui.getKeyboardAvoidMode();
      ui.setKeyboardAvoidMode(KeyboardAvoidMode.RESIZE);
    } else if (!resize && this.previousAvoidMode !== undefined) {
      ui.setKeyboardAvoidMode(this.previousAvoidMode);
      this.previousAvoidMode = undefined;
    }
    this.panel = name;
    this.refreshTaskRows();
  }

  private activate(tab: Page): void {
    if (!tab.active) {
      tab.active = true;
      this.pages = this.pages.slice();
    }
  }

  private visit(url: string, tab: Page = this.current, fromCopy: boolean = false): void {
    if (!isWebUrl(url) && !isLocalPage(url)) {
      return;
    }
    if (tab.id === this.current.id) {
      this.open('');
    }
    if (tab.offlineId) {
      this.remember(tab);
      tab.reading++;
      tab.offlineId = '';
      tab.copy = undefined;
      if (!fromCopy) {
        tab.packId = '';
        tab.trail = [];
        tab.step = -1;
      }
    }
    tab.home = false;
    tab.failed = false;
    tab.preview = '';
    tab.address = url;
    tab.title = '';
    tab.progress = 4;
    this.updateActivePages();
    if (!tab.ready) {
      if (!tab.active) {
        tab.prepare(url);
        this.activate(tab);
      } else {
        tab.pending = url;
      }
      return;
    }
    try {
      tab.pending = '';
      if (url === GUIDE) {
        tab.controller.loadUrl($rawfile('coast.html'));
      } else if (url === LAKE) {
        tab.controller.loadUrl($rawfile('lake.html'));
      } else {
        tab.controller.loadUrl(url);
      }
    } catch {
      tab.failed = true;
      tab.progress = 100;
    }
  }

  private editAddress(value: string): void {
    this.draft = value;
    this.suggestions = this.editing && this.settings.showSuggestions && !this.current.incognito ?
      this.matchSuggestions(value.trim().toLowerCase()) : [];
  }

  private matchSuggestions(text: string): Link[] {
    const data: Link[] = [];
    if (this.settings.history) {
      for (const row of this.inputs) {
        if (!row.input.toLowerCase().includes(text)) { continue; }
        const recent: Link = { title: row.input, url: '', time: row.time };
        data.push(recent);
        if (data.length >= (text ? 1 : 3)) { break; }
      }
    }
    if (!text) { return data; }
    const seen = new Set<string>();
    if (data.length) {
      const custom = this.start.customSearch ? this.start.search : '';
      seen.add(suggestionKey(destination(data[0].title, this.settings.engine, custom)));
    }
    const append = (source: Link[]): void => {
      for (const item of source) {
        if (data.length === 3) { break; }
        if (!matches(item, text)) { continue; }
        const key = suggestionKey(item.url);
        if (seen.has(key)) { continue; }
        seen.add(key);
        data.push(item);
      }
    };
    append(this.favorites);
    if (this.settings.history && data.length < 3) { append(this.visits); }
    return data;
  }

  private submit(): void {
    const url = destination(this.draft, this.settings.engine, this.start.customSearch ? this.start.search : '');
    if (url) {
      if (this.settings.history && !this.current.incognito && !this.safety && canRetain(url)) {
        const next = recentInputs(this.inputs, this.draft, Date.now());
        if (next !== this.inputs) {
          this.inputs = next;
          this.put('inputs', JSON.stringify(next));
        }
      }
      this.visit(url);
    } else {
      this.toast('请输入有效网址或搜索词');
    }
  }

  private changePage(tab: Page): void {
    if (tab.id !== this.current.id) { this.stopCapture(this.current); }
    this.remember();
    this.open('');
    if (tab.incognito) {
      this.collecting = 0;
    } else {
      this.selectedNormal = tab.id;
    }
    if (tab.id === this.floating || tab.incognito) {
      this.floating = 0;
    }
    if (!tab.offlineId) {
      this.activate(tab);
    } else if (!tab.copy) {
      this.loadCopy(tab);
    }
    tab.opened = Date.now();
    this.current = tab;
    this.updateActivePages();
    this.queuePicture(tab);
    this.scheduleUpdateCheck();
    this.saveTabs();
  }

  private newPage(incognito: boolean = this.current.incognito, url: string = '', background: boolean = false,
    handler?: ControllerHandler): void {
    if (this.pages.length >= LIMIT) {
      this.toast('最多打开 12 个标签，请先关闭一个');
      return;
    }
    const tab = new Page(this.nextId++, incognito);
    const initial = !url && !incognito && !handler && this.start.mode === 2 ? this.start.address : url;
    tab.prepare(initial);
    tab.home = !initial && !handler;
    tab.active = true;
    tab.handler = handler;
    tab.popup = !!handler;
    tab.parent = this.current.id;
    this.pages.push(tab);
    if (!background) {
      this.changePage(tab);
    } else {
      this.toast('已在后台打开');
      this.saveTabs();
    }
  }

  private removePage(tab: Page): void {
    const index = this.pages.findIndex((p: Page) => p.id === tab.id);
    if (index < 0) {
      return;
    }
    if (tab.id === this.floating) {
      this.floating = 0;
    }
    if (tab.id === this.collecting) {
      this.collecting = 0;
    }
    this.stopCapture(tab);
    this.remember(tab);
    if (this.settings.history && !tab.incognito && !tab.home && !tab.offlineId && (canRetain(tab.address) || isLocalPage(tab.address))) {
      const item: Link = { title: tab.title || displayAddress(tab.address), url: tab.address, time: Date.now() };
      this.closed = [item, ...this.closed].slice(0, 20);
    }
    const tray = this.panel === '标签页';
    const scope = this.privateList;
    const filter = this.query;
    this.pages.splice(index, 1);
    this.updateActivePages();
    if (this.pages.length === 0) {
      this.newPage(false);
    } else if (this.current.id === tab.id) {
      const same = this.pages.filter((p: Page) => p.incognito === tab.incognito);
      const next = same.find((entry: Page) => entry.id === tab.parent) ||
        this.pages.slice(index).find((entry: Page) => entry.incognito === tab.incognito) || same[same.length - 1];
      if (next) {
        this.changePage(next);
      } else if (tab.incognito) {
        this.changePage(this.pages[0]);
      } else {
        this.newPage(false);
      }
    }
    if (tray && this.panel !== '标签页') {
      this.open('标签页');
      this.privateList = scope;
      this.query = filter;
      this.restoreScroll();
    }
    this.saveTabs();
  }

  private handleKeys(event: KeyEvent): boolean {
    if (event.type !== KeyType.Down || this.busy || !this.inForeground) { return false; }
    const key = event.keyCode;
    if (key === KeyCode.KEYCODE_ESCAPE) {
      if (this.panel || this.editing || this.finding || this.fullscreen || this.chromeHidden) { return this.onBackPress(); }
      return false;
    }
    if (this.panel || this.fullscreen || this.editing || this.finding) { return false; }
    const ctrl = event.getModifierKeyState?.(['Ctrl']) === true;
    const shift = event.getModifierKeyState?.(['Shift']) === true;
    if (event.getModifierKeyState?.(['Alt'])) { return false; }
    if (key === KeyCode.KEYCODE_F11 && this.webReady()) { this.chromeHidden = !this.chromeHidden; return true; }
    if (key === KeyCode.KEYCODE_F5 && !this.current.home) { this.reloadOrStop(); return true; }
    if (!ctrl || this.chromeHidden) { return false; }
    if (Date.now() - this.lastShortcut < 220) { return false; }
    if (key === KeyCode.KEYCODE_T && shift && !this.current.incognito) {
      const item = this.closed[0];
      if (item && this.pages.length < LIMIT) { this.closed = this.closed.slice(1); this.newPage(false, item.url); }
      else { this.toast(item ? '请先关闭一个标签' : '没有最近关闭的网页'); }
    } else if (key === KeyCode.KEYCODE_T) { this.newPage(); }
    else if (key === KeyCode.KEYCODE_W) { this.removePage(this.current); }
    else if (key === KeyCode.KEYCODE_TAB) { this.cycle(shift ? -1 : 1); }
    else if (key === KeyCode.KEYCODE_L && (!this.current.offlineId || this.current.home)) {
      this.getUIContext().getFocusController().requestFocus('jian-address');
    } else if (key === KeyCode.KEYCODE_H) { this.open('历史'); }
    else if (key === KeyCode.KEYCODE_J) { this.open('下载'); }
    else if (key === KeyCode.KEYCODE_B) { this.open('书签'); }
    else if (key === KeyCode.KEYCODE_D) { this.toggleFavorite(); }
    else if (key === KeyCode.KEYCODE_F && this.webReady()) { this.startFind(); }
    else if (key === KeyCode.KEYCODE_R && !this.current.home) { this.reloadOrStop(); }
    else { return false; }
    this.lastShortcut = Date.now();
    return true;
  }

  private resetSwipe(): void {
    this.swipeToward = 0;
    this.swipeDistance = 0;
  }

  private previewSwipe(x: number): void {
    if (this.editing || this.finding || this.panel || !this.settings.gesture) { return; }
    const list = this.pages.filter((p: Page) => p.incognito === this.current.incognito);
    const target = list[list.findIndex((p: Page) => p.id === this.current.id) + (x > 0 ? -1 : 1)];
    this.swipeToward = target?.id || 0;
    this.swipeDistance = Math.max(-this.viewWidth, Math.min(x, this.viewWidth));
  }

  @Builder
  private SwipePreview() {
    ForEach(this.pages.filter((tab: Page) => tab.id === this.swipeToward), (page: Page) => {
      Column({ space: 8 }) {
        if (page.incognito || page.home) {
          Image(page.incognito ? $r('app.media.chrome_private') : $r('app.media.app_icon')).width(44).height(44)
        } else if (isLocalPage(page.address)) {
          Image(page.address === GUIDE ? $rawfile('coast.jpg') : $rawfile('lake.jpg'))
            .width('100%').height(92).objectFit(ImageFit.Cover).borderRadius(10)
        } else if (page.preview && this.settings.history && !page.offlineId) {
          Image(page.preview).width('100%').height(92).objectFit(ImageFit.Cover).borderRadius(10)
        }
        Text(page.incognito ? '无痕标签' : (page.home ? '首页' : page.title || displayAddress(page.address)))
          .fontSize(14).fontColor(INK).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
      }.width(210).padding(12).backgroundColor(CARD).borderRadius(15).shadow({ radius: 13, color: '#44243950' })
      .translate({ x: this.swipeDistance * 0.25 }).hitTestBehavior(HitTestMode.None)
    }, (page: Page) => page.id.toString())
  }

  private cycle(step: number): void {
    const same = this.pages.filter((p: Page) => p.incognito === this.current.incognito);
    const index = same.findIndex((p: Page) => p.id === this.current.id);
    if (same[index + step]) {
      this.changePage(same[index + step]);
    }
  }

  private home(): void {
    this.remember();
    this.open('');
    this.stopCapture(this.current);
    this.current.home = true;
    this.updateActivePages();
    this.saveTabs();
  }

  private navigate(back: boolean): void {
    const tab = this.current;
    this.closeInput();
    if (tab.home) {
      if (!back && tab.address) {
        tab.home = false;
        if (tab.offlineId && !tab.copy) { this.loadCopy(tab); }
        this.updateActivePages();
        this.saveTabs();
      }
      return;
    }
    if (tab.offlineId) {
      const step = tab.step + (back ? -1 : 1);
      if (step < 0) {
        this.home();
      } else if (step < tab.trail.length) {
        const entry = this.copies.find((item: Copy) => item.id === tab.trail[step] && item.packId === tab.packId);
        if (entry) {
          this.displayCopy(tab, entry, step);
        } else {
          this.toast('这一页已移出资料包');
        }
      }
      return;
    }
    try {
      if (back && !tab.hasPreviousPage()) {
        this.home();
        return;
      }
      if (back) {
        tab.controller.backward();
      } else if (tab.controller.accessForward()) {
        tab.controller.forward();
      }
    } catch {
      if (back) {
        this.home();
      } else {
        this.toast('暂时无法切换页面');
      }
    }
  }

  private reloadOrStop(): void {
    const tab = this.current;
    if (tab.failed) {
      this.visit(tab.address);
      return;
    }
    try {
      if (tab.progress < 100) {
        tab.controller.stop();
        tab.progress = 100;
      } else {
        tab.controller.refresh();
      }
    } catch {
      this.toast('网页暂时无法刷新');
    }
  }



  private floatTab(tab: Page): void {
    if (tab.incognito || tab.home || tab.failed || tab.offlineId || !tab.address) {
      this.toast('只能悬浮普通网页');
      return;
    }
    if (tab.id === this.current.id || this.current.incognito) {
      const next = this.pages.find((p: Page) => !p.incognito && p.id !== tab.id);
      if (next) {
        this.changePage(next);
      } else if (this.pages.length < LIMIT) {
        this.newPage(false);
      } else {
        this.toast('请保留另一个普通标签');
        return;
      }
    }
    this.open('');
    this.activate(tab);
    this.floating = tab.id;
    this.updateActivePages();
    this.floatX = Math.max(8, this.viewWidth - this.floatWidth() - 10);
    this.floatY = 10;
  }

  private floatWidth(): number {
    return Math.min(365, this.viewWidth - 20, Math.max(250, this.viewWidth * 0.45));
  }

  private floatHeight(): number {
    return Math.max(110, Math.min(315, this.viewHeight * 0.52));
  }

  private expandFloat(): void {
    const tab = this.pages.find((p: Page) => p.id === this.floating);
    this.floating = 0;
    if (tab) {
      this.changePage(tab);
    }
  }

  @Builder
  private FloatBar() {
    Row({ space: 4 }) {
      Text('浮窗  ·  拖动').fontSize(13).fontColor(INK).layoutWeight(1).padding({ left: 10 })
        .height(38).gesture(PanGesture().onActionStart(() => {
          this.originX = this.floatX;
          this.originY = this.floatY;
        }).onActionUpdate((e) => {
          this.floatX = Math.max(0, Math.min(this.originX + e.offsetX, this.viewWidth - this.floatWidth()));
          this.floatY = Math.max(0, Math.min(this.originY + e.offsetY, this.viewHeight - this.floatHeight() - 108));
        }))
      Button('展开').fontSize(13).height(29).fontColor(INK).backgroundColor(CARD).onClick(() => this.expandFloat())
      Button('收起').fontSize(13).height(29).fontColor(INK).backgroundColor(CARD)
        .onClick(() => { this.floating = 0; this.updateActivePages(); })
    }.height(38).width(this.floatWidth()).backgroundColor(CHOSEN).padding({ right: 5 }).zIndex(6)
    .borderRadius({ topLeft: 12, topRight: 12 }).position({ x: this.floatX, y: this.floatY })
  }

  private webReady(): boolean {
    return !this.current.home && !this.current.offlineId && this.current.ready && !this.current.failed && !!this.current.address;
  }

  private attach(tab: Page): void {
    tab.ready = true;
    try {
      tab.defaultUA = tab.controller.getUserAgent();
      tab.controller.enableIntelligentTrackingPrevention(this.settings.tracking);
    } catch {}
    this.applyFilter(tab);
    try {
      tab.delegate = this.downloads.attach(tab.controller, tab.incognito);
    } catch {
      this.toast('此设备不支持下载管理');
    }
    if (tab.handler) {
      try {
        tab.handler.setWebController(tab.controller);
        tab.handler = undefined;
      } catch {
        tab.failed = true;
      }
    } else if (tab.pending) {
      this.visit(tab.pending, tab);
    }
  }

  private finished(tab: Page, address: string): void {
    if (tab.offlineId || !address || address === 'about:blank' || !this.pages.some((p: Page) => p.id === tab.id)) {
      return;
    }
    tab.progress = 100;
    tab.updateHistory();
    this.updateActivePages();
    if (tab.failed || (!isWebUrl(address) && !isLocalPage(address))) {
      return;
    }
    tab.address = address;
    try {
      tab.title = (tab.controller.getTitle() || tab.title).slice(0, 180);
    } catch {}
    if (tab.incognito) {
      return;
    }
    this.saveTabs();
    if (canRetain(address) && this.settings.history) {
      const link: Link = { title: tab.title || address, url: address, time: Date.now() };
      this.visits = [link, ...this.visits.filter((v: Link) => v.url !== address)].slice(0, 500);
      this.put('visits', JSON.stringify(this.visits));
      this.queuePicture(tab);
    }
    if (this.collecting === tab.id && !tab.home && this.current.id === tab.id &&
      this.inForeground && this.pack === collectionSite(address) && (canRetain(address) || isLocalPage(address))) {
      this.capture(true, true);
    }
  }

  private ruleFor(tab: Page): SiteRule | undefined {
    if (tab.incognito || !this.sites.length) { return undefined; }
    const site = originOf(tab.address);
    return this.sites.find((rule: SiteRule) => rule.origin === site);
  }

  private allowScripts(tab: Page): boolean {
    return isLocalPage(tab.address) || (this.settings.scripts && !this.safety && !this.ruleFor(tab)?.noScripts);
  }

  private changeSite(origin: string, field: number): void {
    if (!origin || this.current.incognito) { return; }
    const current = this.sites.find((v: SiteRule) => v.origin === origin);
    const next: SiteRule = { origin: origin, noScripts: !!current?.noScripts, noImages: !!current?.noImages,
      noPopups: !!current?.noPopups, exemptAds: !!current?.exemptAds, blockSensors: !!current?.blockSensors,
      blockFill: !!current?.blockFill };
    if (field === 0) { next.noScripts = !next.noScripts; }
    if (field === 1) { next.noImages = !next.noImages; }
    if (field === 2) { next.noPopups = !next.noPopups; }
    if (field === 3) { next.exemptAds = !next.exemptAds; }
    if (field === 6) { next.blockFill = !next.blockFill; }
    if (field === 5) {
      next.blockSensors = !next.blockSensors;
      if (next.blockSensors) {
        this.pages.forEach((page: Page) => { if (originOf(page.address) === origin) { this.stopCapture(page); } });
      }
    }
    const rules = this.sites.filter((entry: SiteRule) => entry.origin !== origin);
    if (field !== 4 && (next.noScripts || next.noImages || next.noPopups || next.exemptAds || next.blockSensors || next.blockFill)) {
      if (rules.length >= 500) { this.toast('已达 500 个网站上限'); return; }
      rules.unshift(next);
    }
    this.sites = rules;
    this.pages.forEach((page: Page) => this.applyFilter(page));
    this.put('sites', JSON.stringify(rules));
    this.toast('已更新，刷新网页后生效');
  }

  private siteMenu(site: string): void {
    const rule = this.sites.find((v: SiteRule) => v.origin === site);
    this.choose(site, [
      (rule?.noScripts ? '✓ ' : '') + '禁止网页脚本',
      (rule?.noImages ? '✓ ' : '') + '禁止网络图片',
      (rule?.noPopups ? '✓ ' : '') + '禁止打开弹窗',
      (rule?.exemptAds ? '✓ ' : '') + '不使用基础广告过滤',
      (rule?.blockFill ? '✓ ' : '') + '禁止系统自动填充',
      (rule?.blockSensors ? '✓ ' : '') + '禁止相机、麦克风和位置请求'
    ], (index: number) => this.changeSite(site, index === 4 ? 6 : index));
  }

  private editScript(site: string): void {
    if (this.current.incognito || !site || scriptSite(site) !== site) { return; }
    this.scriptFrom = this.panel;
    this.scriptOrigin = site;
    this.scriptDraft = this.siteScripts.find((entry: SiteScript) => entry.origin === site)?.source || '';
    this.open('用户脚本');
  }

  private async importScript(): Promise<void> {
    const site = this.scriptOrigin;
    try {
      const content = await readSelectedText(0.25);
      if (!content || this.panel !== '用户脚本' || this.scriptOrigin !== site || this.current.incognito) { return; }
      if (content.length > SCRIPT_LENGTH) { this.toast('脚本不能超过 65536 字符'); return; }
      this.scriptDraft = content;
    } catch { this.toast('请选择 UTF-8 的 JavaScript 文本文件'); }
  }

  private async saveScript(remove: boolean): Promise<void> {
    const site = this.scriptOrigin;
    if (this.writingScript || this.current.incognito || !site || this.panel !== '用户脚本') { return; }
    const next = this.siteScripts.filter((entry: SiteScript) => entry.origin !== site);
    if (!remove) {
      if (!this.scriptDraft.trim()) { this.toast('请先填写脚本'); return; }
      if (next.length >= SCRIPT_COUNT) { this.toast('最多可保存 32 个网站的脚本'); return; }
      next.unshift({ origin: site, source: this.scriptDraft });
    }
    this.writingScript = true;
    try {
      await this.lib.write('site-scripts', JSON.stringify(next));
      this.siteScripts = next;
      if (this.panel === '用户脚本' && site === this.scriptOrigin) {
        this.toast(remove ? '已删除本站脚本' : '已保存在本机，需手动运行');
        if (remove) { this.open(this.scriptFrom); }
      }
    } catch { this.toast('用户脚本保存失败'); }
    finally { this.writingScript = false; }
  }

  private runScript(): void {
    const tab = this.current;
    const address = tab.address;
    const version = tab.generation;
    const item: SiteScript = { origin: this.scriptOrigin, source: this.scriptDraft };
    const allowed = (): boolean => this.panel === '用户脚本' && !!item.origin && item.origin === this.scriptOrigin &&
      item.origin === scriptSite(tab.address) && item.source === this.scriptDraft && this.current.id === tab.id &&
      tab.generation === version && address === tab.address && this.webReady() && !tab.incognito &&
      this.inForeground && this.allowScripts(tab) && !this.safety;
    if (!allowed() || !item.source.trim()) { this.toast('请在允许脚本的本站普通网页中运行'); return; }
    this.confirm('在 ' + item.origin + ' 运行一次？脚本能读取和更改网页内容。仅运行你信任的代码。', async () => {
      try {
        if (!allowed() || tab.controller.getUrl() !== address) { this.toast('网页已变化，请重新打开'); return; }
        tab.ranScript = true;
        const result = decodeResult(await tab.controller.runJavaScript(pageScript(item, address)));
        if (!allowed()) { return; }
        if (result === 'ok') { this.open(''); this.toast('已运行本站脚本'); }
        else { this.toast(result === 'skip' ? '网页已变化或含有登录表单，已跳过' : '网页限制运行或脚本出错'); }
      } catch { this.toast('此页无法运行脚本'); }
    });
  }

  private stopCapture(tab: Page): void {
    if (!tab.accessingMedia) { return; }
    tab.accessingMedia = false;
    try { tab.controller.closeCamera(); } catch {}
    try { tab.controller.stopMicrophone(); } catch {}
  }

  private canRequest(tab: Page, site: string, generation: number): boolean {
    return !!site && site.startsWith('https://') && this.inForeground && !this.safety && !this.panel &&
      !tab.incognito && !tab.offlineId && !tab.home && !this.editing && !tab.failed && this.current.id === tab.id &&
      generation === tab.generation && site === originOf(tab.address) && !this.ruleFor(tab)?.blockSensors;
  }

  private async askWebsite(tab: Page, origin: string, access: AccessRequest, serial: number = -1): Promise<boolean> {
    const site = originOf(origin);
    const generation = tab.generation;
    if (this.askingAccess || !this.canRequest(tab, site, generation)) { return false; }
    const context = this.getUIContext().getHostContext() as common.UIAbilityContext;
    if (!context) { return false; }
    this.askingAccess = true;
    try {
      const result = await this.getUIContext().getPromptAction().showDialog({
        title: '允许本次网页请求？',
        message: site + '\n请求使用' + access.label + '。仅在你信任这个网站时允许。',
        buttons: [{ text: '拒绝', color: '#64778C' }, { text: '本次允许', color: '#3579BA' }]
      });
      if (result.index !== 1 || !this.canRequest(tab, site, generation) ||
        (serial >= 0 && serial !== tab.locationSerial)) { return false; }
      const permitted = await systemAllows(context, access);
      return permitted && this.canRequest(tab, site, generation) && (serial < 0 || serial === tab.locationSerial);
    } catch { return false; }
    finally { this.askingAccess = false; }
  }

  private async requestMedia(tab: Page, request: PermissionRequest): Promise<void> {
    let resources: string[] = [];
    let permitted = false;
    try {
      resources = request.getAccessibleResource();
      const access = mediaAccess(resources);
      if (access) { permitted = await this.askWebsite(tab, request.getOrigin(), access); }
    } catch { permitted = false; }
    try {
      if (permitted) { request.grant(resources); tab.accessingMedia = true; }
      else { request.deny(); }
    } catch { /* Navigation may have cancelled the pending request. */ }
  }

  private async requestLocation(tab: Page, event: OnGeolocationShowEvent): Promise<void> {
    const serial = ++tab.locationSerial;
    const access: AccessRequest = { permissions: ['ohos.permission.APPROXIMATELY_LOCATION', 'ohos.permission.LOCATION'],
      label: '精确位置' };
    const permitted = await this.askWebsite(tab, event.origin, access, serial);
    if (serial !== tab.locationSerial) { return; }
    try { event.geolocation.invoke(event.origin, permitted, false); } catch {}
  }

  private async exportPdf(): Promise<void> {
    const tab = this.current;
    if (this.printing || !this.webReady() || tab.incognito) { return; }
    const generation = tab.generation;
    const source = tab.address;
    this.printing = true;
    try {
      const result = await tab.controller.createPdf({ width: 8.27, height: 11.69, marginLeft: 0.35, marginRight: 0.35,
        marginTop: 0.4, marginBottom: 0.4, scale: 1, shouldPrintBackground: true });
      if (!result) { throw new Error('empty PDF'); }
      if (generation !== tab.generation || source !== tab.address || tab.id !== this.current.id ||
        !this.inForeground || this.panel !== '网页信息') { return; }
      if (await savePdf(safeName(tab.title || '网页').slice(0, 76), result.pdfArrayBuffer())) {
        this.toast('PDF 已保存');
      }
    } catch { this.toast('未能保存 PDF，请检查网页和保存位置'); }
    finally { this.printing = false; }
  }

  private copyLink(url: string): void {
    const cleaned = cleanLink(url);
    if (url === cleaned) { this.copy(url); return; }
    this.choose('复制网址', ['复制原网址', '移除跟踪参数后复制'], (choice: number) => {
      this.copy(choice ? cleaned : url);
    });
  }

  private filterEnabled(tab: Page): boolean {
    return this.settings.block && (this.safety || !this.ruleFor(tab)?.exemptAds);
  }

  private applyFilter(tab: Page): void {
    if (!tab.ready) { return; }
    try {
      tab.controller.enableAdsBlock(this.filterEnabled(tab));
      tab.nativeFilter = tab.controller.isAdsBlockEnabled();
    } catch { tab.nativeFilter = false; }
  }

  private countBlocked(tab: Page, count: number): void {
    tab.blocked += count;
    if (!tab.incognito) { this.blocked += count; }
  }

  private filterResource(request: WebResourceRequest, tab: Page): WebResourceResponse | null {
    if (request.isMainFrame() || !this.filterEnabled(tab) || !this.filter.matches(request.getRequestUrl())) {
      return null;
    }
    const empty = new WebResourceResponse();
    empty.setResponseData('');
    empty.setResponseCode(204);
    empty.setReasonMessage('No Content');
    empty.setResponseMimeType('text/plain');
    empty.setResponseEncoding('utf-8');
    this.countBlocked(tab, 1);
    return empty;
  }

  private async installRules(domains: string[]): Promise<void> {
    try {
      await this.lib.write('filter', domains.join('\n'));
      this.filter.replace(domains);
      this.customDomains = domains.length;
      this.toast('过滤规则已更新，刷新网页后生效');
    } catch { this.toast('无法保存规则，已保留原设置'); }
  }

  private async importRules(): Promise<void> {
    try {
      const raw = await readSelectedText(4);
      if (!raw) { return; }
      const list = await taskpool.execute(readDomains, raw) as ParsedRules;
      if (this.current.incognito || this.panel !== '过滤规则') { return; }
      if (!list.domains.length) { this.toast('未找到可用域名，已保留原设置'); return; }
      this.confirm('用 ' + list.domains.length + ' 条域名替换当前自定义规则？跳过 ' + list.skipped +
        ' 行不支持的规则。内置规则会保留。', () => this.installRules(list.domains));
    } catch { this.toast('文件无效、超过 4 MB 或多于 3 万条域名'); }
  }

  private intercept(request: WebResourceRequest, tab: Page): boolean {
    const url = request.getRequestUrl();
    if (!request.isMainFrame()) {
      if (this.filterEnabled(tab) && this.filter.matches(url)) {
        this.countBlocked(tab, 1);
        return true;
      }
      return false;
    }
    if (this.safety && isWebUrl(tab.address) && isWebUrl(url) &&
      originOf(tab.address) !== originOf(url) && !request.isRequestGesture()) {
      return true;
    }
    return url !== 'about:blank' && !isLocalPage(url) && !isWebUrl(url);
  }

  private desktop(): void {
    const tab = this.current;
    try {
      tab.controller.setCustomUserAgent(tab.desktop ? tab.defaultUA : DESKTOP);
      tab.desktop = !tab.desktop;
      this.open('');
      if (this.webReady()) {
        tab.controller.refresh();
      }
    } catch {
      this.toast('无法更改网页模式');
    }
  }

  private startFind(): void {
    this.open('');
    this.finding = true;
    this.count = '';
  }

  private find(text: string): void {
    this.query = text;
    this.count = '';
    try {
      if (text) {
        this.current.controller.searchAllAsync(text);
      } else {
        this.current.controller.clearMatches();
      }
    } catch {}
  }

  private stopFind(): void {
    this.finding = false;
    this.find('');
  }

  private async openTranslation(): Promise<void> {
    const tab = this.current;
    const generation = tab.generation;
    const saved = tab.selected;
    let text = '';
    if (this.webReady() && this.allowScripts(tab)) {
      try {
        text = decodeResult(await tab.controller.runJavaScript(
          'String(window.getSelection()).trim().slice(0,1500)'));
      } catch {}
    }
    if (this.current.id === tab.id && generation === tab.generation && this.inForeground) {
      this.translation = (text || saved).slice(0, 1500);
      tab.selected = '';
      this.open('翻译');
    }
  }

  private async translationBody(): Promise<string> {
    const tab = this.current;
    if (!this.webReady() || tab.incognito || !this.allowScripts(tab) || this.safety || this.panel !== '翻译') { return ''; }
    const gen = tab.generation;
    const address = tab.address;
    const data = await extract(tab.controller, this.extraction, address);
    if (this.panel !== '翻译' || this.current.id !== tab.id || gen !== tab.generation || address !== tab.address) { return ''; }
    return data.text;
  }

  private async capture(save: boolean, automatic: boolean = false): Promise<void> {
    const tab = this.current;
    if (!this.webReady() || (tab.incognito && save) || (!isLocalPage(tab.address) &&
      (!this.allowScripts(tab) || !canRetain(tab.address)))) {
      if (!automatic) {
        this.toast('当前页面暂不支持提取正文');
      }
      return;
    }
    const generation = tab.generation;
    const address = tab.address;
    const site = collectionSite(address);
    const collecting = this.collecting === tab.id && this.pack === site;
    const source = this.copies.find((entry: Copy) => entry.id === tab.trail[tab.step]);
    const linked = source && source.packId === tab.packId && collectionSite(source.url) === site;
    const packId = collecting ? this.packId : (linked ? tab.packId : '');
    const folder = collecting ? this.packName : (linked ? source?.folder || site : '');
    try {
      const article = await extract(tab.controller, this.extraction, address);
      if (tab.id !== this.current.id || generation !== tab.generation || tab.address !== address ||
        tab.home || tab.offlineId || !this.inForeground || (automatic &&
        (this.collecting !== tab.id || this.packId !== packId || this.pack !== site))) {
        return;
      }
      if (save) {
        const existing = linked && source?.url === address && source?.packId === packId ? source.id : '';
        const saved = await this.shelf.save(this.lib, article, packId, folder, existing);
        this.copies = this.shelf.items.slice();
        for (const page of this.pages) {
          if (page.offlineId !== saved.id || page.revision === (saved.revision || saved.id)) { continue; }
          const home = page.home;
          this.bindCopy(page, saved, page.step);
          page.home = home;
          if (this.current.id === page.id && !home) { this.loadCopy(page); }
        }
        if (linked && packId === tab.packId && tab.trail[tab.step] !== saved.id) {
          tab.trail = [...tab.trail.slice(0, tab.step + 1), saved.id];
          tab.step = tab.trail.length - 1;
        }
        if (!automatic && this.current.id === tab.id && tab.generation === generation) {
          this.open('');
          this.toast('已保存到离线资料');
        }
      } else {
        this.article = article;
        this.open('阅读');
      }
    } catch {
      if (!automatic) {
        this.toast('无法提取正文，请检查页面内容、表单和存储空间');
      } else if (this.collecting === tab.id && this.current.id === tab.id && generation === tab.generation) {
        this.toast('本页未收集，请检查正文、表单或剩余空间');
      }
    }
  }

  private packs(site: string = ''): Copy[] {
    const seen = new Set<string>();
    return this.copies.filter((item: Copy) => {
      if (!item.packId || seen.has(item.packId) || (site && collectionSite(item.url) !== site)) {
        return false;
      }
      seen.add(item.packId);
      return true;
    });
  }

  private collect(): void {
    if (this.collecting) {
      this.collecting = 0;
      this.open('');
      this.toast('已停止收集');
    } else if (!this.webReady() || this.current.incognito || (!isLocalPage(this.current.address) &&
      (!canRetain(this.current.address) || !this.allowScripts(this.current)))) {
      this.toast('请先在普通标签打开可阅读的网页');
    } else if (this.packs(collectionSite(this.current.address)).length) {
      this.open('收集网页');
    } else {
      this.beginCollection();
    }
  }

  private beginCollection(entry?: Copy): void {
    const site = collectionSite(this.current.address);
    if (!site || this.current.incognito || !this.webReady() || (entry && collectionSite(entry.url) !== site)) {
      this.toast('网页已切换，请重新选择');
      return;
    }
    this.pack = site;
    this.collectX = Math.max(6, this.viewWidth - 204);
    this.collectY = 10;
    this.packId = entry?.packId || stamp();
    const count = this.packs(site).length;
    this.packName = entry?.folder || (site + (count ? ' · ' + (count + 1) : ''));
    this.collecting = this.current.id;
    this.open('');
    this.capture(true);
  }

  private remember(tab: Page = this.current, opened: boolean = false): void {
    if (!tab.offlineId || !tab.copy || tab.home) {
      return;
    }
    this.shelf.progress(this.lib, tab.offlineId, tab.packId, tab.revision, tab.offset, opened).then(() => {
      this.copies = this.shelf.items.slice();
    }).catch(() => this.toast('阅读进度保存失败'));
  }

  private bindCopy(tab: Page, item: Copy, step: number = -1): void {
    tab.reading++;
    tab.offlineId = item.id;
    tab.revision = item.revision || item.id;
    tab.packId = item.packId || '';
    tab.copy = undefined;
    tab.offset = item.offset;
    tab.preview = '';
    tab.address = item.url;
    tab.title = item.title;
    tab.home = false;
    tab.failed = false;
    tab.progress = 100;
    if (step < 0) {
      tab.trail = [...tab.trail.slice(0, tab.step + 1), item.id].slice(-100);
      tab.step = tab.trail.length - 1;
    } else {
      tab.step = step;
    }
  }

  private async loadCopy(tab: Page): Promise<void> {
    const serial = ++tab.reading;
    const item = this.copies.find((entry: Copy) => entry.id === tab.offlineId && entry.packId === tab.packId);
    try {
      if (!item) {
        throw new Error('missing article');
      }
      const article = await this.shelf.read(this.lib, item);
      if (serial === tab.reading && tab.offlineId === item.id) {
        tab.revision = item.revision || item.id;
        tab.copy = article;
        if (this.current.id === tab.id) {
          this.remember(tab, true);
        }
      }
    } catch {
      if (serial === tab.reading) {
        tab.failed = true;
        this.toast('离线副本无法读取');
      }
    }
  }

  private displayCopy(tab: Page, item: Copy, step: number = -1): void {
    this.remember(tab);
    this.open('');
    if (this.collecting === tab.id) {
      this.collecting = 0;
    }
    if (tab.ready) {
      try {
        tab.controller.stop();
        tab.controller.pauseAllMedia();
      } catch {}
    }
    this.stopCapture(tab);
    this.bindCopy(tab, item, step);
    this.updateActivePages();
    this.loadCopy(tab);
    this.saveTabs();
  }

  private readCopy(item: Copy): void {
    if (this.current.incognito) {
      return;
    }
    if (this.current.trail.length && this.current.packId === item.packId &&
      (this.current.packId || this.current.offlineId === item.id)) {
      this.displayCopy(this.current, item, this.current.offlineId === item.id ? this.current.step : -1);
      return;
    }
    if (this.pages.length >= LIMIT) {
      this.toast('最多打开 12 个标签，请先关闭一个');
      return;
    }
    const tab = new Page(this.nextId++);
    this.bindCopy(tab, item);
    this.pages.push(tab);
    this.changePage(tab);
  }

  private follow(link: Link): void {
    const tab = this.current;
    const source = this.copies.find((row: Copy) => row.id === tab.offlineId && row.packId === tab.packId &&
      (row.revision || row.id) === tab.revision);
    if (!source) { this.toast('文章已变更，请从目录重新打开'); return; }
    const next = this.copies.find((row: Copy) => row.url === link.url && row.packId === source?.packId);
    if (next) {
      this.displayCopy(tab, next);
    } else if (isLocalPage(link.url)) {
      this.visit(link.url, tab, true);
    } else {
      this.confirm('此链接没有离线副本。联网打开原网页？', () => {
        if (tab.id === this.current.id) { this.visit(link.url, tab, true); }
      });
    }
  }

  private offlineAgain(): void {
    const tab = this.current;
    const item = this.copies.find((entry: Copy) => entry.url === tab.address && entry.packId === tab.packId &&
      (tab.packId || entry.id === tab.trail[tab.step]));
    if (!item) {
      this.toast('当前网址还没有副本，请先保存当前网页');
      return;
    }
    this.displayCopy(tab, item, item.id === tab.trail[tab.step] ? tab.step : -1);
  }

  private showShelf(packId: string = ''): void {
    this.open('离线资料');
    this.group = packId;
    this.recentFirst = false;
  }

  private async organize(packId: string, name: string, onlyId: string = ''): Promise<void> {
    try {
      await this.shelf.organize(this.lib, packId, name, onlyId);
      this.copies = this.shelf.items.slice();
      if (this.packId === packId) {
        if (name) { this.packName = name; }
        if (!this.copies.some((item: Copy) => item.packId === packId)) { this.collecting = 0; }
      }
      for (const tab of this.pages) {
        if (!name && tab.packId === packId && (!onlyId || tab.trail[tab.step] === onlyId)) {
          tab.packId = '';
          tab.trail = tab.trail.slice(tab.step, tab.step + 1);
          tab.step = 0;
        } else if (onlyId && tab.packId === packId && tab.trail.includes(onlyId)) {
          tab.step = tab.trail.slice(0, tab.step + 1).filter((id: string) => id !== onlyId).length - 1;
          tab.trail = tab.trail.filter((id: string) => id !== onlyId);
        }
      }
      this.saveTabs();
      this.showShelf(this.copies.some((item: Copy) => item.packId === packId) ? packId : '');
    } catch {
      this.toast('资料包暂时无法更改');
    }
  }

  private addMedia(tab: Page, url: string, details?: MediaLink): void {
    if (!tab.sniffing || typeof url !== 'string' || url.length > 4096 || !isWebUrl(url) ||
      (!details?.media && !/\.(mp4|m4v|webm|mov|m3u8|mp3|aac|ogg|wav)(?:$|[?#])/i.test(url))) {
      return;
    }
    const found = tab.media.find((entry: MediaLink) => entry.url === url);
    if (found && !details?.media) { return; }
    const entry: MediaLink = { url: url, media: !!details?.media,
      height: details && Number.isInteger(details.height) && details.height > 0 ? details.height : 0,
      duration: details && Number.isInteger(details.duration) && details.duration > 0 ? details.duration : 0 };
    if (!found && tab.media.length >= 60 && !entry.media) { return; }
    tab.media = [entry, ...tab.media.filter((row: MediaLink) => row.url !== url)].slice(0, 60);
  }

  private mediaInfo(entry: MediaLink): string {
    const quality = entry.height ? entry.height + 'p  ·  ' : '';
    const time = entry.duration ? Math.floor(entry.duration / 60) + ':' +
      (entry.duration % 60).toString().padStart(2, '0') + '  ·  ' : '';
    return quality + time + originOf(entry.url);
  }

  private async scan(): Promise<void> {
    const tab = this.current;
    if (!this.webReady() || !this.allowScripts(tab) || this.safety) {
      this.toast('请先在允许脚本的网页打开视频');
      return;
    }
    tab.sniffing = true;
    const gen = tab.generation;
    try {
      const data = decodeResult(await tab.controller.runJavaScript(this.mediaScript));
      if (gen === tab.generation && data.length <= 300000) {
        (JSON.parse(data) as MediaLink[]).slice(0, 60).reverse()
          .forEach((entry: MediaLink) => this.addMedia(tab, entry.url, entry));
      }
    } catch {}
    if (this.current.id === tab.id && tab.generation === gen && tab.sniffing) {
      this.open('视频资源');
    }
  }

  private playFile(item: Transfer): void {
    if (this.current.incognito || item.status !== '已完成' || !this.tasks.some((row: Transfer) => row.id === item.id)) { return; }
    const path = this.downloads.path(item);
    this.beginPlayback('file://' + path, 'download-' + item.id);
  }

  private play(url: string): void {
    if (isWebUrl(url)) { this.beginPlayback(url, canRetain(url) ? url : ''); }
  }

  private beginPlayback(url: string, source: string): void {
    const key = this.current.incognito || !this.settings.history || !source ? '' : playbackKey(source);
    const resume = this.playback.position(key);
    const tab = this.current.id;
    const from = this.panel;
    const start = (seconds: number): void => {
      if (tab !== this.current.id || this.panel !== from) { return; }
      try { this.current.controller.pauseAllMedia(); } catch {}
      this.videoFrom = from;
      this.videoKey = key;
      this.videoStart = seconds;
      this.video = url;
      this.videoExpanded = false;
      this.videoPip = false;
      this.videoLegacy = false;
      this.open('播放');
    };
    if (resume > 0) {
      const label = Math.floor(resume / 60) + ':' + (resume % 60).toString().padStart(2, '0');
      this.choose('上次播放到 ' + label, ['继续播放', '从头播放'], (index: number) => start(index ? 0 : resume));
    } else { start(0); }
  }

  private download(url: string): void {
    if (this.current.incognito || !isWebUrl(url)) {
      this.toast('请先切换到普通标签');
      return;
    }
    try {
      this.current.controller.startDownload(url);
    } catch {
      this.toast('无法新建下载');
    }
  }

  private downloadMedia(url: string): void {
    if (!isHls(url)) {
      this.download(url);
    } else if (!this.current.incognito && !this.safety) {
      this.downloads.startHls(url, this.current.controller);
    }
  }

  private async chooseFiles(result: FileSelectorResult): Promise<void> {
    try {
      const paths = await new picker.DocumentViewPicker().select();
      result.handleFileList(paths);
    } catch {
      result.handleFileList([]);
    }
  }

  onBackPress(): boolean {
    if (!this.panel && this.floating && !this.editing && !this.finding) {
      this.floating = 0;
      this.updateActivePages();
    } else if (this.fullscreen) {
      this.fsHandler?.exitFullScreen();
      this.fullscreen = false;
    } else if (this.chromeHidden) {
      this.chromeHidden = false;
    } else if (this.editing) {
      this.closeInput();
    } else if (this.finding) {
      this.stopFind();
    } else if (this.panel === '下载' && this.renamingTask) {
      this.renamingTask = '';
    } else if (this.panel === '下载' && this.checked.length) {
      this.checked = [];
    } else if (this.panel === '阅读') {
      this.open('');
    } else if (this.panel === '管理资料包') {
      this.showShelf(this.group);
    } else if (this.panel === '离线资料' && this.group) {
      this.showShelf();
    } else if (this.panel === '清除浏览记录') {
      this.open(this.clearFrom);
    } else if (this.panel === '编辑书签') {
      this.open('书签');
    } else if (this.panel === '新手教程') {
      this.open('关于与使用指南');
    } else if (this.panel === '编辑快捷方式') {
      this.open('首页设置');
    } else if (this.panel === '用户脚本') {
      this.open(this.scriptFrom);
    } else if (['关于与使用指南', '首页设置', '自定义搜索', '站点设置', '清除数据', '过滤规则'].includes(this.panel)) {
      this.open('设置');
    } else if (this.panel === '播放') {
      if (this.videoPip) { this.toast('请先点小窗的关闭或还原按钮'); }
      else if (this.videoExpanded) { this.videoExpanded = false; }
      else { this.open(this.videoFrom); }
    } else if (this.panel) {
      this.open('');
    } else if (!this.current.home) {
      this.navigate(true);
    } else if (this.pages.length > 1 || this.current.incognito) {
      this.removePage(this.current);
    } else {
      return false;
    }
    return true;
  }

  @Builder
  private BrowserView(tab: Page) {
    Web({ src: tab.initial, controller: tab.controller, incognitoMode: tab.incognito })
      .width(this.floating === tab.id ? this.floatWidth() : '100%')
      .height(this.floating === tab.id ? this.floatHeight() : '100%')
      .position({ x: this.floating === tab.id ? this.floatX : 0, y: this.floating === tab.id ? this.floatY + 38 : 0 })
      .zIndex(this.floating === tab.id ? 5 : 0)
      .visibility((this.floating === tab.id && !this.panel && !this.fullscreen && !this.current.incognito) ||
        (this.current.id === tab.id && !this.current.offlineId && !this.current.home && !this.current.failed &&
        (!this.panel || this.panel === '菜单' || this.panel === '网页工具' || this.panel === '翻译' ||
        (this.panel === '标签页' && this.privateList === tab.incognito))) ?
          Visibility.Visible : Visibility.Hidden)
      .javaScriptAccess(this.allowScripts(tab))
      .domStorageAccess(!tab.incognito)
      .geolocationAccess(!tab.incognito && !this.safety && !this.ruleFor(tab)?.blockSensors)
      .onPermissionRequest((event) => { if (event) { this.requestMedia(tab, event.request); } })
      .onGeolocationShow((event) => { if (event) { this.requestLocation(tab, event); } })
      .onGeolocationHide(() => { tab.locationSerial++; })
      .enableAutoFill(this.settings.systemFill && !this.safety && !tab.incognito && !tab.ranScript &&
        !this.ruleFor(tab)?.blockFill && tab.id === this.current.id &&
        !tab.home && !tab.offlineId && !this.panel && this.inForeground && tab.address.startsWith('https://'))
      .fileAccess(false)
      .mixedMode(MixedMode.None)
      .zoomAccess(true)
      .textZoomRatio(this.settings.zoom)
      .onlineImageAccess(this.settings.images && !this.ruleFor(tab)?.noImages)
      .darkMode(this.settings.dark ? WebDarkMode.On : WebDarkMode.Off)
      .forceDarkAccess(this.settings.dark && this.settings.darkPages)
      .multiWindowAccess(!this.safety && !this.ruleFor(tab)?.noPopups)
      .onWindowNew((event) => {
        if (!this.safety && !this.ruleFor(tab)?.noPopups && event && event.isUserTrigger &&
          (tab.id === this.current.id || tab.id === this.floating) &&
          (!event.targetUrl || event.targetUrl === 'about:blank' || isWebUrl(event.targetUrl))) {
          if (this.floating === tab.id) { this.expandFloat(); }
          this.newPage(tab.incognito, '', false, event.handler);
        }
      })
      .onWindowExit(() => { if (tab.popup) { this.removePage(tab); } })
      .onControllerAttached(() => this.attach(tab))
      .onLoadIntercept((event) => event ? this.intercept(event.data, tab) : false)
      // API 23 declares a non-null callback, but ArkWeb uses null to keep the original network response.
      .onInterceptRequest((event) => this.filterResource(event.request, tab) as WebResourceResponse)
      .onAdsBlocked((event) => {
        if (event && event.adsBlocked && this.filterEnabled(tab)) { this.countBlocked(tab, event.adsBlocked.length); }
      })
      .onContextMenuShow((event) => this.contextMenu(tab, event))
      .onPageBegin((event) => {
        if (event && !tab.offlineId && event.url !== 'about:blank') {
          this.stopCapture(tab);
          tab.locationSerial++;
          tab.generation++;
          tab.ranScript = false;
          tab.failed = false;
          tab.address = event.url;
          tab.blocked = 0;
          this.applyFilter(tab);
          tab.title = '';
          tab.selected = '';
          tab.preview = '';
          tab.media = [];
          tab.progress = 5;
        }
      })
      .onProgressChange((event) => {
        if (event && !tab.offlineId && !tab.failed) {
          tab.progress = event.newProgress;
        }
      })
      .onTitleReceive((event) => {
        if (event && !tab.offlineId && event.title !== 'about:blank') {
          tab.title = event.title.slice(0, 180);
        }
      })
      .onPageEnd((event) => { if (event) { this.finished(tab, event.url); } })
      .onRefreshAccessedHistory((event) => {
        if (event && !tab.offlineId && event.isMainFrame !== false && isWebUrl(event.url)) {
          if (tab.address !== event.url) {
            // Same-document navigation need not emit onPageBegin.
            tab.preview = '';
            tab.address = event.url;
            this.queuePicture(tab);
          }
          tab.updateHistory();
        }
      })
      .onErrorReceive((event) => {
        if (event && !tab.offlineId && event.request.isMainFrame() && event.error.getErrorCode() !== -3) {
          tab.progress = 100;
          tab.failed = true;
          tab.updateHistory();
        }
      })
      .onSearchResultReceive((event) => {
        if (event && this.finding && tab.id === this.current.id) {
          this.count = (event.numberOfMatches ? event.activeMatchOrdinal + 1 : 0) + '/' + event.numberOfMatches;
        }
      })
      .onResourceLoad((event) => { if (!this.safety && tab.sniffing && event && this.allowScripts(tab)) { this.addMedia(tab, event.url); } })
      .onTextSelectionChange((value: string) => { tab.selected = value.slice(0, 1500); })
      .editMenuOptions(this.selection)
      .onShowFileSelector((event) => {
        if (this.floating === tab.id && !this.panel && !this.current.incognito) { this.expandFloat(); }
        if (!event || this.current.id !== tab.id) {
          return false;
        }
        this.chooseFiles(event.result);
        return true;
      })
      .onFullScreenEnter((event) => {
        if (this.floating === tab.id) { this.expandFloat(); }
        this.fsHandler = event.handler;
        this.fullscreen = true;
      })
      .onFullScreenExit(() => { this.fullscreen = false; })
      .onRenderExited(() => { if (!tab.offlineId) { tab.failed = true; tab.progress = 100; } })
  }

  private shortcuts(): Shortcut[] {
    return this.current.incognito ? defaultShortcuts() : this.start.shortcuts;
  }

  private async chooseWallpaper(): Promise<void> {
    try {
      const data = await selectWallpaper();
      if (!data) { return; }
      await this.lib.write('wallpaper', data);
      this.wallpaper = data;
      this.start.background = 3;
      this.saveStart();
      this.toast('背景已更新');
    } catch { this.toast('未更换背景，已保留当前设置'); }
  }

  @Builder
  private ShortcutGrid() {
    Flex({ wrap: FlexWrap.Wrap }) {
      ForEach(this.shortcuts(), (item: Shortcut, index: number) => {
        Column({ space: 6 }) {
          Text(item.title.slice(0, 1)).fontSize(20).fontWeight(FontWeight.Bold)
            .fontColor(this.settings.dark ? INK : ['#058581', '#384ED2', '#232D3D', '#39658F'][index % 4])
            .width(46).height(46).borderRadius(15).backgroundColor(CARD).textAlign(TextAlign.Center)
          Text(item.title).fontSize(13).fontColor(INK).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
        }.width('25%').padding({ left: 3, right: 3, top: 5, bottom: 7 })
        .gesture(GestureGroup(GestureMode.Exclusive,
          LongPressGesture().onAction(() => { if (!this.current.incognito) { this.shortcutOptions(index); } }),
          TapGesture().onAction(() => this.visit(item.url))))
      }, (item: Shortcut, i: number) => i.toString() + item.url + item.title)
    }.width('100%')
  }

  @Builder
  private HomeSettings() {
    Scroll() {
      Column({ space: 10 }) {
        if (this.panel === '自定义搜索') {
          this.Hint('输入以 https:// 开头的搜索网址，用 %s 标出搜索词的位置。搜索词会发送给此网站。')
          TextInput({ text: this.searchDraft, placeholder: 'https://example.org/search?q=%s' }).maxLength(1024)
            .backgroundColor(CARD).fontColor(INK).onChange((v: string) => { this.searchDraft = v; })
          Row({ space: 10 }) {
            if (this.start.search) {
              this.Action('移除模板', () => {
                this.start.search = '';
                this.start.customSearch = false;
                this.saveStart();
                this.open('设置');
              })
            }
            Blank()
            Button('保存并启用').backgroundColor(ACCENT).onClick(() => {
              if (!validSearch(this.searchDraft.trim())) { this.toast('请检查 HTTPS 地址和 %s 占位符'); return; }
              this.start.search = this.searchDraft.trim();
              this.start.customSearch = true;
              this.saveStart();
              this.open('设置');
            })
          }.width('100%')
        } else if (this.panel === '编辑快捷方式') {
          TextInput({ text: this.shortcutTitle, placeholder: '名称' }).maxLength(32).backgroundColor(CARD).fontColor(INK)
            .onChange((v: string) => { this.shortcutTitle = v; })
          TextInput({ text: this.shortcutUrl, placeholder: 'https://' }).maxLength(4096).backgroundColor(CARD).fontColor(INK)
            .onChange((v: string) => { this.shortcutUrl = v; })
          Button('保存到首页').backgroundColor(ACCENT).onClick(() => this.saveShortcut())
        } else {
          Row() {
            this.Item('普通首页和新标签', ['简浏览器首页', '空白页', '指定网址'][this.start.mode], () => {
              this.choose('普通首页和新标签', ['简浏览器首页', '空白页', '使用下方网址'], (choice: number) => {
                if (choice === 2) { this.setHomeAddress(); return; }
                this.start.mode = choice;
                this.saveStart();
              });
            })
          }.width('100%').backgroundColor(CARD).borderRadius(14)
          Row({ space: 6 }) {
            TextInput({ text: this.startDraft, placeholder: '自定义首页 https://' }).layoutWeight(1).maxLength(4096)
              .backgroundColor(CARD).fontColor(INK).onChange((v: string) => { this.startDraft = v; })
            this.Action('设为首页', () => this.setHomeAddress())
          }.width('100%')
          Row() {
            this.Item('首页背景', ['跟随主题', '灯塔', '山湖', '本机图片'][this.start.background], () => {
              this.choose('首页背景', ['跟随主题', '灯塔', '山湖', '从图库选择'], (choice: number) => {
                if (choice === 3) { this.chooseWallpaper(); return; }
                this.start.background = choice;
                this.saveStart();
                if (this.wallpaper) { this.wallpaper = ''; this.put('wallpaper', ''); }
              });
            })
          }.width('100%').backgroundColor(CARD).borderRadius(14)
          Row() {
            Text('首页快捷方式').layoutWeight(1).fontColor(INK).fontWeight(FontWeight.Medium)
            this.Action('添加', () => this.editShortcut(-1))
          }.width('100%').padding(6)
          ForEach(this.start.shortcuts, (item: Shortcut, index: number) => {
            Row() {
              this.Item(item.title, item.url, () => this.shortcutOptions(index))
              this.Action('编辑', () => this.editShortcut(index))
            }.width('100%').padding({ right: 10 }).backgroundColor(CARD).borderRadius(14)
          }, (item: Shortcut, index: number) => item.url + item.title + index)
          this.Action('恢复默认快捷方式', () => this.confirm('用默认的四个网站替换全部首页快捷方式？', () => {
            this.start.shortcuts = defaultShortcuts();
            this.saveStart();
          }))
        }
      }.width('100%').padding({ bottom: 18 })
    }.width('100%').layoutWeight(1).align(Alignment.Top)
  }

  private setHomeAddress(): void {
    const url = this.startDraft.trim();
    if (!canRetain(url)) { this.toast('请填写普通网页的完整网址'); return; }
    this.start.address = url;
    this.start.mode = 2;
    this.saveStart();
    this.toast('已设为普通首页');
  }

  @Builder
  private StartPage() {
    Stack() {
      if (!this.current.incognito && this.start.background && this.start.mode === 0) {
        Image(this.start.background === 1 ? $rawfile('coast.jpg') :
          (this.start.background === 2 ? $rawfile('lake.jpg') : this.wallpaper))
          .width('100%').height('100%').objectFit(ImageFit.Cover).opacity(0.28)
      }
      if (this.current.incognito || this.start.mode !== 1) {
        this.HomeContent()
      }
    }.width('100%').height('100%').backgroundColor(PAPER)
  }

  @Builder
  private HomeContent() {
    Scroll() {
      Column() {
        Row({ space: 12 }) {
          Image($r('app.media.app_icon')).width(48).height(48).borderRadius(13)
          Text(this.current.incognito ? '无痕浏览' : '简浏览器').fontSize(28).fontWeight(FontWeight.Bold).fontColor(INK)
        }.margin({ top: this.wide ? 22 : 65, bottom: 22 })

        if (this.settings.showShortcuts) { this.ShortcutGrid() }

        if (this.current.incognito) {
          Text('无痕网页不会加入历史、恢复列表或离线资料。网站和网络服务仍可看到访问。')
            .fontColor(MUTED).fontSize(14).lineHeight(24).margin({ top: 24 }).padding(18).backgroundColor(CARD).borderRadius(16)
        } else if (this.settings.homeCard) {
        Row({ space: 16 }) {
          Image($r('app.media.coast_card')).width('38%').height(94).objectFit(ImageFit.Cover)
          Column({ space: 6 }) {
            Text('离线试读  ·  沿途').fontSize(12).fontColor(MUTED)
            Text('去看灯塔').fontSize(20).fontWeight(FontWeight.Medium).fontColor(INK)
          }.alignItems(HorizontalAlign.Start).layoutWeight(1)
          Image($r('app.media.nav_forward')).width(21).height(21).margin({ right: 16 })
        }.margin({ top: 22 }).width('100%').backgroundColor(CARD).borderRadius(18)
        .clip(true).onClick(() => this.visit(GUIDE))

        }
        if (!this.current.incognito && this.favorites.length > 0) {
          Text('书签').fontColor(INK).fontSize(16).fontWeight(FontWeight.Medium)
            .width('100%').margin({ top: 20, bottom: 8 })
          ForEach(this.favorites.slice().sort((a: Link, b: Link) => Number(!!b.pinned) - Number(!!a.pinned)).slice(0, 5), (item: Link) => {
            Row({ space: 10 }) {
              SitePicture({ url: item.url, bookmark: true, store: this.previews })
              Column({ space: 3 }) {
                Text(item.title).fontSize(15).fontColor(INK).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
                Text(item.url).fontSize(12).fontColor(MUTED).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
              }.alignItems(HorizontalAlign.Start).layoutWeight(1)
            }.width('100%').padding(12).borderRadius(12).margin({ bottom: 6 })
            .backgroundColor(CARD).onClick(() => this.newPage(false, item.url))
          }, (item: Link) => item.url + item.title + this.pictureVersion)
        }
        if (!this.current.incognito) {
          Text('自定义首页').fontColor(INK).fontSize(14).padding(12).onClick(() => this.open('首页设置'))
        }
      }.width('90%').constraintSize({ maxWidth: 540 }).padding({ bottom: 24 })
    }.width('100%').height('100%').align(Alignment.Top)
  }


  private atTop(): boolean {
    return (this.viewWidth >= 680 ? this.settings.tabletTopBar : this.settings.topBar) &&
      (!this.current.offlineId || this.current.home);
  }

  @Builder
  private ProgressLine() {
    Row() {
      if (!this.current.home && this.current.progress < 100) {
        Row().height(2).width(this.current.progress + '%').backgroundColor(ACCENT)
      }
    }.height(2).backgroundColor($r('app.color.line')).width('100%')
  }

  @Builder
  private Toolbar() {
    Row({ space: 1 }) {
      if (this.finding) {
        TextInput({ placeholder: '在网页内查找', text: this.query }).layoutWeight(1).height(40)
          .backgroundColor(FIELD).fontColor(INK).defaultFocus(true).onChange((v: string) => this.find(v))
          .onSubmit(() => this.current.controller.searchNext(true))
        Text(this.count).fontSize(13).fontColor(MUTED).padding(5)
        ToolButton({ icon: $r('app.media.nav_back'), label: '上一处', wide: this.wide, dark: this.settings.dark,
          action: () => this.current.controller.searchNext(false) })
        ToolButton({ icon: $r('app.media.nav_forward'), label: '下一处', wide: this.wide, dark: this.settings.dark,
          action: () => this.current.controller.searchNext(true) })
        ToolButton({ icon: $r('app.media.nav_close'), label: '结束查找', wide: this.wide, dark: this.settings.dark,
          action: () => this.stopFind() })
      } else {
        if (!this.editing) {
          ToolButton({ icon: $r('app.media.nav_back'), label: '返回', wide: this.wide, dark: this.settings.dark,
            available: !this.current.home, action: () => this.navigate(true), hold: () => this.showTabHistory() })
          if (this.wide || this.current.canGoForward()) {
            ToolButton({ icon: $r('app.media.nav_forward'), label: '前进', wide: this.wide, dark: this.settings.dark,
              available: this.current.canGoForward(), action: () => this.navigate(false), hold: () => this.open('网页工具') })
          }
          if (!this.compact || !this.current.canGoForward()) {
            ToolButton({ icon: $r('app.media.nav_home'), label: '首页', wide: this.wide, dark: this.settings.dark,
              action: () => {
                if (this.start.mode === 2 && !this.current.incognito) { this.visit(this.start.address); }
                else { this.home(); }
              }, hold: () => this.open('网页工具') })
          }
        }
        Row() {
          if (this.editing || this.current.home) {
            Text(this.engineName().slice(0, 1)).fontSize(16).fontWeight(FontWeight.Bold)
              .height(36).width(32).textAlign(TextAlign.Center).fontColor(INK)
              .onClick(() => this.chooseEngine())
          }
          TextInput({ text: this.editing ? this.draft : (this.current.home ? '' : displayAddress(this.current.address)),
            placeholder: this.editing ? this.engineName() + '搜索或输入网址' : '搜索或输入网址',
            controller: this.input })
            .id('jian-address').layoutWeight(1).height(40).fontSize(15).fontColor(INK).placeholderColor(MUTED)
            .backgroundColor(Color.Transparent).padding({ left: 6, right: 3 })
            .enterKeyType(EnterKeyType.Go).maxLength(4096).selectAll(true)
            .cancelButton({ style: this.editing ? CancelButtonStyle.INPUT : CancelButtonStyle.INVISIBLE })
            .onFocus(() => {
              this.editing = true;
              this.editAddress(this.current.home || isLocalPage(this.current.address) ? '' : this.current.address);
            })
            .onChange((text: string) => this.editAddress(text)).onSubmit(() => this.submit())
          if (!this.current.home && !this.editing && !this.compact) {
            ToolButton({ icon: this.current.progress < 100 ? $r('app.media.nav_stop') : $r('app.media.nav_reload'),
              label: this.current.progress < 100 ? '停止' : '刷新', wide: this.wide, dark: this.settings.dark,
              action: () => this.reloadOrStop() })
          }
        }.layoutWeight(1).height(42).borderRadius(21)
        .backgroundColor(this.current.incognito ? $r('app.color.private_tint') : FIELD)
        if (this.editing) {
          Button('前往').height(40).width(60).fontSize(15).backgroundColor(ACCENT).onClick(() => this.submit())
          ToolButton({ icon: $r('app.media.nav_close'), label: '取消', wide: this.wide, dark: this.settings.dark,
            action: () => this.closeInput() })
        } else {
          if (this.wide && this.webReady() && !this.current.incognito && isWebUrl(this.current.address)) {
            ToolButton({ icon: this.isSaved() ? $r('app.media.nav_bookmark_saved') : $r('app.media.nav_bookmark'),
              label: this.isSaved() ? '编辑书签' : '添加书签', wide: this.wide, dark: this.settings.dark,
              action: () => this.toggleFavorite() })
          }
          Text(this.pages.filter((t: Page) => t.incognito === this.current.incognito).length.toString())
            .fontSize(14).fontColor(INK).fontWeight(FontWeight.Medium).width(24).height(24)
            .textAlign(TextAlign.Center).borderRadius(6).border({ color: INK, width: 1.6 })
            .margin({ left: 9, right: 9 }).accessibilityText('管理标签页').responseRegion({ x: -8, y: -10, width: 40, height: 44 })
            .gesture(GestureGroup(GestureMode.Exclusive, LongPressGesture().onAction(() => this.newPage()),
              TapGesture().onAction(() => this.open('标签页'))))
          ToolButton({ icon: $r('app.media.chrome_menu'), label: '菜单', wide: this.wide, dark: this.settings.dark,
            action: () => this.open('菜单'), hold: () => this.open('网页工具') })
        }
      }
    }.width('100%').padding({ left: 7, right: 7 }).height(58).backgroundColor(CARD)
    .parallelGesture(PanGesture({ direction: PanDirection.Horizontal, distance: 22 })
      .onActionUpdate((e) => this.previewSwipe(e.offsetX))
      .onActionCancel(() => this.resetSwipe()).onActionEnd((e) => {
      this.resetSwipe();
      if (!this.editing && !this.finding && this.settings.gesture && Math.abs(e.offsetX) > 48) {
        this.cycle(e.offsetX > 0 ? -1 : 1);
      }
    }))
  }

  @Builder
  private Tile(icon: Resource, title: string, action: () => void, available: boolean = true) {
    Column({ space: 6 }) {
      Image(icon).width(24).height(24).invert(this.settings.dark ? 0.9 : 0)
      Text(title).fontSize(13).fontColor(INK).maxLines(1).minFontSize(10).maxFontSize(13)
    }.width('100%').height(71).justifyContent(FlexAlign.Center).borderRadius(12)
    .opacity(available ? 1 : 0.35).enabled(available).onClick(action)
  }

  private saveLayout(): void {
    const layout: Layout = { grid: this.layoutGrid, auto: this.tabSort, menu: this.menuOrder };
    this.put('layout', JSON.stringify(layout));
  }

  private menuRow(row: number): number[] {
    const offset = (this.panel === '网页工具' || this.menuPage === 1 ? 12 : 0) + row * 4;
    return this.menuOrder.slice(offset, offset + 4);
  }

  private reorderMenu(id: number, x: number, y: number): void {
    this.dragItem = -1;
    const pos = this.menuOrder.indexOf(id);
    const col = Math.min(3, Math.max(0, pos % 4 + Math.round(x / (Math.min(this.viewWidth * 0.96 - 12, 514) / 4))));
    const row = Math.min(2, Math.max(0, Math.floor(pos % 12 / 4) + Math.round(y / 71)));
    const to = Math.floor(pos / 12) * 12 + row * 4 + col;
    const next = this.menuOrder.slice();
    next[pos] = next[to];
    next[to] = id;
    this.menuOrder = next;
    this.saveLayout();
  }

  @Builder
  private Entry(id: number) {
    if (id === 0) {
      this.Tile($r('app.media.chrome_bookmark'), '书签', () => this.open('书签'), !this.current.incognito)
    } else if (id === 1) {
      this.Tile($r('app.media.chrome_history'), '历史', () => this.open('历史'), !this.current.incognito)
    } else if (id === 2) {
      this.Tile($r('app.media.chrome_download'), '下载', () => this.open('下载'), !this.current.incognito)
    } else if (id === 3) {
      this.Tile($r('app.media.chrome_archive'), '离线资料', () => this.open('离线资料'), !this.current.incognito)
    } else if (id === 4) {
      this.Tile($r('app.media.nav_add'), '新建标签', () => this.newPage(false))
    } else if (id === 5) {
      this.Tile($r('app.media.chrome_private'), '新建无痕', () => this.newPage(true))
    } else if (id === 6) {
      this.Tile($r('app.media.nav_bookmark_saved'), this.isSaved() ? '编辑书签' : '添加书签',
              () => { this.open(''); this.toggleFavorite(); }, this.webReady() && !this.current.incognito && isWebUrl(this.current.address))
    } else if (id === 7) {
      this.Tile($r('app.media.chrome_toolbox'), '网页工具', () => { this.menuPage = 1; })
    } else if (id === 8) {
      this.Tile($r('app.media.nav_reload'), this.current.progress < 100 ? '停止' : '刷新',
              () => { this.open(''); this.reloadOrStop(); }, !this.current.home)
    } else if (id === 9) {
      this.Tile($r('app.media.chrome_night'), this.settings.dark ? '浅色模式' : '深色模式',
              () => { this.open(''); this.toggleDark(); })
    } else if (id === 10) {
      this.Tile($r('app.media.chrome_clean'), '清除数据', () => this.open('清除数据'), !this.current.incognito)
    } else if (id === 11) {
      this.Tile($r('app.media.chrome_settings'), '设置', () => this.open('设置'))
    } else if (id === 12) {
      this.Tile($r('app.media.chrome_reader'), '阅读模式', () => this.capture(false), this.webReady())
    } else if (id === 13) {
      this.Tile($r('app.media.chrome_save'), '保存离线', () => this.capture(true), this.webReady() && !this.current.incognito)
    } else if (id === 14) {
      this.Tile($r('app.media.chrome_site_offline'), this.collecting ? '停止收集' : '开始收集',
              () => this.collect(), !this.current.incognito && (this.webReady() || !!this.collecting))
    } else if (id === 15) {
      this.Tile($r('app.media.chrome_translate'), '选词翻译', () => this.openTranslation())
    } else if (id === 16) {
      this.Tile($r('app.media.chrome_search'), '页内查找', () => this.startFind(), this.webReady())
    } else if (id === 17) {
      this.Tile($r('app.media.chrome_share'), '复制网址',
              () => { this.copyLink(this.current.address); this.open(''); }, this.webReady() && isWebUrl(this.current.address))
    } else if (id === 18) {
      this.Tile($r('app.media.chrome_desktop'), this.current.desktop ? '手机版' : '电脑版', () => this.desktop())
    } else if (id === 19) {
      this.Tile($r('app.media.chrome_fullscreen'), '全屏浏览',
              () => { this.open(''); this.chromeHidden = true; }, this.webReady())
    } else if (id === 20) {
      this.Tile($r('app.media.chrome_advanced_video'), '视频资源', () => this.scan(), this.webReady())
    } else if (id === 21) {
      this.Tile($r('app.media.chrome_sniffer'), this.current.sniffing ? '停止嗅探' : '开启嗅探', () => {
              if (!this.current.sniffing && (this.safety || !this.allowScripts(this.current))) { this.toast('当前页不允许嗅探'); return; }
              this.current.sniffing = !this.current.sniffing;
              if (!this.current.sniffing) { this.current.media = []; }
              this.open('');
              this.toast(this.current.sniffing ? '已开启，请播放视频或刷新' : '已停止嗅探');
            })
    } else if (id === 22) {
      this.Tile($r('app.media.chrome_font'), '网页字号', () => this.open('设置'))
    } else if (id === 23) {
      this.Tile($r('app.media.chrome_info'), '网页信息', () => this.open('网页信息'), this.webReady())
    }
  }

  @Builder
  private Menu() {
    Stack({ alignContent: Alignment.Bottom }) {
      Column().width('100%').height('100%').backgroundColor('#52203950').onClick(() => this.open(''))
      Column() {
        Row() {
          Text(this.panel === '网页工具' || this.menuPage === 1 ? '网页工具' :
            (this.current.incognito ? '无痕浏览' : '简浏览器')).fontSize(17).fontWeight(FontWeight.Medium)
            .fontColor(INK).layoutWeight(1).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
          if (this.panel === '菜单' && !this.current.incognito && this.hasUpdate()) {
            Button('有更新').fontSize(13).height(31).backgroundColor(ACCENT).onClick(() => this.open('关于与使用指南'))
          }
          if (this.panel === '菜单') {
            Text(this.menuPage === 0 ? '网页工具  ›' : '‹  常用').fontSize(14).fontColor(MUTED).padding(12)
              .onClick(() => { this.menuPage = 1 - this.menuPage; })
          }
          ToolButton({ icon: $r('app.media.nav_close'), label: '收起', wide: this.wide, dark: this.settings.dark,
            action: () => this.open('') })
        }.width('100%').height(48).padding({ left: 16, right: 3 })
        ForEach([0, 1, 2], (row: number) => {
          Row() {
            ForEach(this.menuRow(row), (id: number) => {
              Stack() {
                this.Entry(id)
              }.width('25%').height(71).borderRadius(12).backgroundColor(this.dragItem === id ? CHOSEN : Color.Transparent)
              .gesture(GestureGroup(GestureMode.Sequence,
                LongPressGesture({ duration: 420 }).onAction(() => { this.dragItem = id; }),
                PanGesture().onActionEnd((e) => this.reorderMenu(id, e.offsetX, e.offsetY))
              ).onCancel(() => { this.dragItem = -1; }))
            }, (id: number) => id.toString() + '-' + this.menuOrder.indexOf(id))
          }.width('100%')
        })
        if (this.panel === '菜单') {
          Stack({ alignContent: Alignment.Start }) {
            Row().width(46).height(4).backgroundColor(FIELD).borderRadius(2)
            Row().width(23).height(4).backgroundColor(ACCENT).borderRadius(2)
              .translate({ x: Math.max(0, Math.min(23, this.menuPage * 23 - this.menuDelta / 6)) })
          }.height(12).onClick(() => { this.menuPage = 1 - this.menuPage; })
        }
      }.width('96%').constraintSize({ maxWidth: 526 }).padding({ left: 6, right: 6, bottom: 12 })
      .margin({ bottom: 9 }).borderRadius(24).backgroundColor(CARD)
      .parallelGesture(PanGesture({ direction: PanDirection.Horizontal })
        .onActionUpdate((e) => { if (this.dragItem < 0) { this.menuDelta = e.offsetX; } })
        .onActionCancel(() => { this.menuDelta = 0; })
        .onActionEnd((e) => {
        this.menuDelta = 0;
        if (this.dragItem < 0 && this.panel === '菜单' && Math.abs(e.offsetX) > 25) {
          this.menuPage = e.offsetX < 0 ? 1 : 0;
        }
      }))
    }.width('100%').height('100%')
  }

  @Builder
  private Action(label: string, action: () => void) {
    Button(label).fontSize(14).fontColor(INK).backgroundColor(FIELD).height(35)
      .padding({ left: 13, right: 13 }).onClick(action)
  }

  @Builder
  private Hint(label: string) {
    Text(label).fontSize(14).fontColor(MUTED).lineHeight(22).width('100%').padding(14)
  }

  @Builder
  private Item(label: string, detail: string, action: () => void) {
    Column({ space: 4 }) {
      Text(label).fontSize(16).fontColor(INK).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
      if (detail) {
        Text(detail).fontSize(13).fontColor(MUTED).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
      }
    }.alignItems(HorizontalAlign.Start).layoutWeight(1).padding(13).onClick(action)
  }

  @Builder
  private Search() {
    TextInput({ text: this.query, placeholder: '搜索' + this.panel }).height(40).fontSize(15)
      .enterKeyType(EnterKeyType.Search)
      .fontColor(INK).backgroundColor(CARD).cancelButton({ style: CancelButtonStyle.INPUT })
      .onFocus(() => { this.searchingList = true; })
      .onBlur(() => { this.searchingList = false; })
      .onChange((text: string) => {
        this.query = text;
        if (this.panel === '标签页') { this.restoreScroll(); }
        if (this.panel === '下载') { this.checked = []; this.renamingTask = ''; this.refreshTaskRows(); }
      })
  }

  private compactSearch(): boolean {
    return this.searchingList && this.viewHeight < 330;
  }

  private visibleTabs(): Page[] {
    const keyword = this.query.trim().toLowerCase();
    const list = this.pages.filter((t: Page) => t.incognito === this.privateList &&
      (!keyword || (t.home ? '首页' : t.title + ' ' + displayAddress(t.address) + ' ' + t.address).toLowerCase().includes(keyword)));
    return this.tabSort ? list.sort((a: Page, b: Page) => a.opened - b.opened) : list;
  }

  private moveTab(item: Page, offset: number): void {
    const list = this.visibleTabs();
    const index = list.findIndex((tab: Page) => tab.id === item.id);
    const other = list[Math.max(0, Math.min(list.length - 1, index + offset))];
    if (!other || item.id === other.id || this.tabSort) {
      return;
    }
    const all = this.pages.slice();
    const i = all.findIndex((tab: Page) => tab.id === item.id);
    const j = all.findIndex((tab: Page) => tab.id === other.id);
    all.splice(i, 1);
    all.splice(j, 0, item);
    this.pages = all;
    this.saveTabs();
  }

  private tabMenu(item: Page): void {
    const options = ['切换到此标签', '关闭标签'];
    if (!item.incognito && !item.home && !item.offlineId) {
      options.push(item.keepActive ? '取消后台保活' : '后台保持运行');
      options.push(item.id === this.floating ? '收起浮窗' : '浮窗打开');
    }
    if (!item.home && !item.offlineId && (isLocalPage(item.address) || canRetain(item.address))) {
      options.push('复制标签');
    }
    if (this.pages.some((other: Page) => other.incognito === item.incognito && other.id !== item.id)) {
      options.push('关闭同组其他标签');
    }
    this.choose(item.home ? '首页' : item.title || displayAddress(item.address), options, (index: number) => {
      if (!this.pages.some((page: Page) => page.id === item.id)) { return; }
      if (options[index] === '复制标签') { this.newPage(item.incognito, item.address); return; }
      if (options[index] === '关闭同组其他标签') {
        const others = this.pages.filter((p: Page) => p.incognito === item.incognito && p.id !== item.id);
        this.confirm('关闭同组其他 ' + others.length + ' 个标签？', () => {
          this.changePage(item);
          others.forEach((p: Page) => this.removePage(p));
        });
        return;
      }
      if (index === 0) { this.changePage(item); }
      if (index === 1) { this.removePage(item); }
      if (index === 2) {
        item.keepActive = !item.keepActive;
        this.updateActivePages();
        this.saveTabs();
        this.previewTick++;
      }
      if (index === 3) {
        if (item.id === this.floating) { this.floating = 0; this.updateActivePages(); }
        else { this.floatTab(item); }
      }
    });
  }

  @Builder
  private TabStrip() {
    Row({ space: 5 }) {
      Scroll() {
        Row({ space: 6 }) {
          ForEach(this.pages.filter((page: Page) => page.incognito === this.current.incognito), (tab: Page) => {
            Row() {
              Text(tab.home ? '首页' : tab.title || displayAddress(tab.address)).fontColor(INK).fontSize(14)
                .maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis }).layoutWeight(1)
                .gesture(GestureGroup(GestureMode.Exclusive,
                  LongPressGesture().onAction(() => this.tabMenu(tab)),
                  TapGesture().onAction(() => this.changePage(tab))))
              ToolButton({ icon: $r('app.media.nav_close'), label: '关闭标签', wide: false, dark: this.settings.dark,
                action: () => this.removePage(tab) })
            }.height(42).width(172).padding({ left: 13 }).borderRadius(12)
            .backgroundColor(this.current.id === tab.id ? CHOSEN : CARD)
          }, (tab: Page) => tab.id.toString() + tab.title + tab.address + tab.home.toString())
        }
      }.layoutWeight(1).scrollable(ScrollDirection.Horizontal).align(Alignment.Start)
      ToolButton({ icon: $r('app.media.nav_add'), label: '新建标签', wide: true, dark: this.settings.dark,
        action: () => this.newPage() })
    }.height(52).padding({ left: 9, right: 5 }).width('100%').backgroundColor(PAPER)
  }

  private restoreScroll(): void {
    clearTimeout(this.scrollTimer);
    const saved = this.query ? 0 : (this.privateList ? this.privateIndex : this.trayIndex);
    this.scrollTimer = setTimeout(() => {
      if (this.panel !== '标签页') { return; }
      const limit = this.visibleTabs().length;
      if (limit > 0) {
        try { this.tabScroll.scrollToIndex(Math.min(saved, limit - 1), false, ScrollAlign.START); } catch {}
      }
    }, 50);
  }

  private trayHeight(): number {
    if (this.viewHeight < 480) { return this.viewHeight; }
    const base = this.trayExpanded ? this.viewHeight : Math.max(384, this.viewHeight * 0.73);
    return Math.min(this.viewHeight, Math.max(310, base - this.trayDelta));
  }

  private showTabGrid(): boolean {
    return this.layoutGrid && this.viewHeight >= 330;
  }

  @Builder
  private TrayGrip() {
    Stack() {
      Row().height(5).width(46).backgroundColor(MUTED).opacity(0.55).borderRadius(3)
    }.height(24).width('100%').accessibilityText(this.trayExpanded ? '收起标签面板' : '展开标签面板')
    .gesture(GestureGroup(GestureMode.Exclusive,
      TapGesture().onAction(() => { this.trayExpanded = !this.trayExpanded; }),
      PanGesture({ direction: PanDirection.Vertical, distance: 5 })
        .onActionUpdate((e) => { this.trayDelta = e.offsetY; })
        .onActionEnd((e) => {
          if (Math.abs(e.velocityY) > 500 || Math.abs(e.offsetY) > 26) {
            this.trayExpanded = (Math.abs(e.velocityY) > 500 ? e.velocityY : e.offsetY) < 0;
          }
          this.trayDelta = 0;
        }).onActionCancel(() => { this.trayDelta = 0; })
    ))
  }

  @Builder
  private Tabs() {
    Row({ space: this.compact ? 4 : 8 }) {
      ForEach([false, true], (incognito: boolean) => {
        Button(incognito ? '无痕' : '普通').fontSize(14).height(35)
          .backgroundColor(this.privateList === incognito ? ACCENT : CARD)
          .fontColor(this.privateList === incognito ? Color.White : INK)
          .onClick(() => { this.privateList = incognito; this.query = ''; this.restoreScroll(); })
      })
      Blank()
      if (!this.privateList && !this.current.incognito && this.closed.length &&
        (this.viewHeight >= 480 || this.viewWidth >= 400)) {
        this.Action('最近关闭', () => this.open('最近关闭'))
      }
      Button('新建').fontSize(14).backgroundColor(ACCENT).height(35).onClick(() => this.newPage(this.privateList))
      if (this.viewHeight < 480) {
        ToolButton({ icon: $r('app.media.nav_close'), label: '关闭标签面板', wide: this.wide, dark: this.settings.dark,
          action: () => this.open('') })
      }
    }.width('100%')
    if (this.pages.length > 3 || this.query || this.searchingList) {
      this.Search()
    }
    if (this.viewHeight >= 330) {
      Row({ space: 6 }) {
        Button(this.layoutGrid ? '列表' : '网格').height(31).fontColor(INK).backgroundColor(CARD).fontSize(13)
          .onClick(() => { this.layoutGrid = !this.layoutGrid; this.saveLayout(); this.restoreScroll(); })
        Button(this.tabSort ? '按访问时间' : '手动排序').height(31).fontColor(INK).backgroundColor(CARD).fontSize(13)
          .onClick(() => { this.tabSort = !this.tabSort; this.saveLayout(); this.restoreScroll(); })
        if (this.viewWidth < 400 && this.viewHeight < 480 && !this.privateList && !this.current.incognito && this.closed.length) {
          this.Action('最近关闭', () => this.open('最近关闭'))
        } else if (this.wide) {
          Text(this.tabSort ? '长按管理标签' : '长按拖动排序').fontSize(13).fontColor(MUTED)
        }
        Blank()
        if (!this.compact) {
          Text((this.query ? '匹配 ' : '共 ') + this.visibleTabs().length + ' 项').fontSize(13).fontColor(MUTED)
        }
      }.width('100%')
    }
    if (!this.visibleTabs().length) {
      this.Hint(this.query ? '没有匹配的标签页' : (this.privateList ? '还没有无痕标签页' : '还没有普通标签页'))
    }
    Grid(this.tabScroll) {
      ForEach(this.visibleTabs(), (item: Page) => {
        GridItem() {
          Column() {
          if (this.showTabGrid()) {
            Stack() {
              if (item.incognito) {
                Image($r('app.media.chrome_private')).height(32).width(32).invert(this.settings.dark ? 0.9 : 0)
              } else if (item.home) {
                Image($r('app.media.app_icon')).height(42).width(42).borderRadius(12)
              } else if (isLocalPage(item.address)) {
                Image(item.address === GUIDE ? $rawfile('coast.jpg') : $rawfile('lake.jpg'))
                  .width('100%').height('100%').objectFit(ImageFit.Cover)
              } else if (!item.offlineId && item.preview && this.settings.history) {
                Image(item.preview).width('100%').height('100%').objectFit(ImageFit.Cover)
              } else {
                Text(item.offlineId ? '离线阅读' : originOf(item.address)).fontColor(MUTED).fontSize(14)
                  .maxLines(2).padding(10)
              }
            }.height(92).backgroundColor(FIELD).width('100%').onClick(() => this.changePage(item))
          }
          Row() {
            this.Item((item.id === this.floating ? '悬浮  ·  ' : (item.offlineId && !item.home ? '离线  ·  ' : '')) +
              (item.keepActive ? '保活  ·  ' : '') +
              (item.home ? '首页' : (item.title || displayAddress(item.address))),
              item.home ? (item.incognito ? '无痕浏览' : '简浏览器') : displayAddress(item.address),
              () => this.changePage(item))
            if (this.viewWidth >= 400 || !this.showTabGrid()) {
              Button('···').height(32).width(38).fontSize(15).accessibilityText('管理标签')
                .backgroundColor(FIELD).fontColor(INK).onClick(() => this.tabMenu(item))
            }
            ToolButton({ icon: $r('app.media.nav_close'), label: '关闭此标签', wide: this.wide, dark: this.settings.dark,
              action: () => this.removePage(item) })
          }.width('100%').height(66)
          }.borderRadius(16).clip(true).backgroundColor(item.id === this.current.id ? CHOSEN : CARD)
          .border({ color: item.id === this.current.id ? ACCENT : Color.Transparent, width: 2 })
        }.height(this.showTabGrid() ? 162 : 70).gesture(GestureGroup(GestureMode.Sequence,
          LongPressGesture({ duration: 400 }).onAction(() => {
            if (this.tabSort) { this.tabMenu(item); } else { this.toast('拖动以调整位置'); }
          }),
          PanGesture().onActionEnd((e) => {
            const grid = this.showTabGrid();
            const columns = grid ? 2 : 1;
            const move = Math.round(e.offsetY / (grid ? 170 : 78)) * columns +
              (grid ? Math.round(e.offsetX * 2 / this.viewWidth) : 0);
            this.moveTab(item, move);
          })
        ))
      }, (item: Page) => item.id.toString() + item.address + item.title + item.home.toString() +
        item.offlineId + this.floating + this.previewTick + this.showTabGrid().toString())
    }.columnsTemplate(this.showTabGrid() ? '1fr 1fr' : '1fr').columnsGap(8).rowsGap(8).width('100%').layoutWeight(1)
    .onScrollIndex((first: number) => {
      if (this.query || first < 0) { return; }
      if (this.privateList) { this.privateIndex = first; } else { this.trayIndex = first; }
    })
    if (this.visibleTabs().length > 1 && this.viewHeight >= 330) {
      this.Action(this.query ? '关闭匹配的标签' : '关闭本组标签', () => this.confirmCloseTabs())
    }
  }

  private confirmCloseTabs(): void {
    const list = this.visibleTabs();
    if (!list.length) { return; }
    const scope = this.privateList ? '无痕' : '普通';
    this.confirm('关闭' + (this.query ? '匹配的 ' : '本组的 ') + list.length + ' 个' + scope + '标签？', () => {
      this.open('');
      // Remove the current page last so the browser activates a replacement only once.
      const current = this.current;
      list.forEach((item: Page) => { if (item.id !== current.id) { this.removePage(item); } });
      if (list.some((item: Page) => item.id === current.id)) { this.removePage(current); }
    });
  }

  private libraryRows(): Link[] {
    const data = this.panel === '书签' ? this.favorites : (this.panel === '历史' ? this.visits : this.closed);
    const rows = data.filter((item: Link) => (!this.group || item.folder === this.group) &&
      (!this.historySite || originOf(item.url) === this.historySite) && matches(item, this.query));
    if (this.panel !== '书签') { return rows; }
    const times = new Map<string, number>();
    if (this.bookSort === 2) {
      this.visits.forEach((visit: Link) => times.set(visit.url, visit.time || 0));
    }
    return rows.sort((first: Link, second: Link) => {
      if (!!first.pinned !== !!second.pinned) { return first.pinned ? -1 : 1; }
      if (this.bookSort === 1) { return first.title.localeCompare(second.title); }
      if (this.bookSort === 2) { return (times.get(second.url) || 0) - (times.get(first.url) || 0); }
      return 0;
    });
  }

  private folders(): string[] {
    const data: Link[] = this.panel === '离线资料' ? this.copies : this.favorites;
    return Array.from(new Set<string>(['', ...data.map((link: Link) => link.folder || '')]));
  }

  @Builder
  private Groups(values: string[]) {
    Scroll() {
      Row({ space: 6 }) {
        ForEach(values, (v: string) => {
          Text(v.replace('https://', '').replace('http://', '') || '全部').fontSize(14)
            .backgroundColor(this.group === v ? ACCENT : CARD)
            .fontColor(this.group === v ? Color.White : INK)
            .padding({ left: 14, right: 14, top: 8, bottom: 8 }).borderRadius(18)
            .onClick(() => {
              this.group = v;
              this.checked = [];
              this.renamingTask = '';
              if (this.panel === '下载') { this.saveFilter(); }
            })
        }, (v: string) => v)
      }
    }.width('100%').height(38).scrollable(ScrollDirection.Horizontal).align(Alignment.Start)
  }

  @Builder
  private BookEditor() {
    TextInput({ text: this.editTitle, placeholder: '书签名称' }).maxLength(180).fontColor(INK)
      .backgroundColor(CARD).onChange((text: string) => { this.editTitle = text; })
    TextInput({ text: this.editURL, placeholder: '网页地址' }).maxLength(4096).fontColor(INK)
      .backgroundColor(CARD).onChange((value: string) => { this.editURL = value; })
    TextInput({ text: this.editFolder, placeholder: '文件夹名称，子目录用「 / 」分隔' }).maxLength(512).fontColor(INK)
      .backgroundColor(CARD).onChange((text: string) => { this.editFolder = text; })
    if (this.folders().length > 1) {
      Scroll() {
        Row({ space: 7 }) {
          ForEach(this.folders(), (folder: string) => {
            this.Action(folder || '根目录', () => { this.editFolder = folder; })
          })
        }
      }.width('100%').height(38).scrollable(ScrollDirection.Horizontal).align(Alignment.Start)
    }
    Row({ space: 8 }) {
      if (this.originalURL) {
        this.Action('移除书签', () => this.confirm('移除这条书签？', async () => {
          if (await this.writeBooks(this.favorites.filter((entry: Link) => entry.url !== this.originalURL), '已移除书签')) {
            this.open('书签');
          }
        }))
      }
      Blank()
      Button('保存').fontSize(15).backgroundColor(ACCENT).onClick(() => this.saveBook())
    }.width('100%')
  }

  private bookOptions(item: Link): void {
    this.getUIContext().getPromptAction().showActionMenu({ title: item.title, buttons: [
      { text: '当前标签打开', color: '#3579BA' }, { text: '后台打开', color: '#3579BA' },
      { text: '编辑书签', color: '#3579BA' }, { text: '复制网址', color: '#3579BA' },
      { text: item.pinned ? '取消置顶' : '置顶到首页', color: '#3579BA' }
    ] }).then((result) => {
      if (result.index === 0) { this.visit(item.url); }
      if (result.index === 1) { this.newPage(false, item.url, true); }
      if (result.index === 2) { this.editBook(item); }
      if (result.index === 3) { this.copyLink(item.url); }
      if (result.index === 4) {
        const updated: Link = { url: item.url, title: item.title, folder: item.folder, pinned: !item.pinned };
        const others = this.favorites.filter((entry: Link) => entry.url !== item.url);
        this.writeBooks(updated.pinned ? [updated, ...others] : [...others, updated], updated.pinned ? '已置顶' : '已取消置顶');
      }
    }).catch(() => {});
  }

  @Builder
  private LibraryList() {
    this.Search()
    if (!this.compactSearch() && this.panel === '历史' && this.historySite) {
      this.Action('全部历史  ›  ' + this.historySite.slice(0, 32), () => { this.historySite = ''; })
    }
    if (!this.compactSearch() && this.panel === '书签' && this.folders().length > 1) {
      this.Groups(this.folders())
    }
    if (!this.libraryRows().length) {
      this.Hint(this.query ? '没有匹配的记录' : '这里还没有记录')
    }
    List({ space: 7 }) {
      ForEach(this.libraryRows(), (item: Link) => {
        ListItem() {
          Row() {
            SitePicture({ url: item.url, bookmark: this.panel === '书签', store: this.previews })
              .margin({ left: 10 }).onClick(() => this.newPage(false, item.url))
            this.Item((item.pinned ? '置顶  ·  ' : '') + item.title, (item.folder ? item.folder + '  ·  ' : '') + displayAddress(item.url),
              () => this.newPage(false, item.url))
            if (this.panel === '书签') {
              this.Action('更多', () => this.bookOptions(item))
            } else {
              if (this.panel === '历史' && !this.historySite) {
                this.Action('同站', () => { this.historySite = originOf(item.url); })
              }
              ToolButton({ icon: $r('app.media.nav_close'), label: '移除', wide: false, dark: this.settings.dark,
                action: () => {
                  if (this.panel === '历史') {
                    this.previews.forget(item.url);
                    this.visits = this.visits.filter((v: Link) => v.url !== item.url);
                    this.put('visits', JSON.stringify(this.visits));
                  } else {
                    this.closed = this.closed.filter((v: Link) => v.url !== item.url);
                  }
                } })
            }
          }.width('100%').padding({ right: 7 }).borderRadius(15).backgroundColor(CARD)
        }
      }, (item: Link, index: number) => this.panel + this.pictureVersion + item.url + item.title + item.folder + index + item.pinned)
    }.width('100%').layoutWeight(1)
    if (!this.compactSearch() && this.panel !== '最近关闭') {
      this.LibraryActions()
    }
  }

  @Builder
  private LibraryActions() {
    Row({ space: 8 }) {
      if (this.panel === '书签') {
        this.Action('新增', () => {
          this.editTitle = '';
          this.editURL = '';
          this.editFolder = this.group;
          this.originalURL = '';
          this.open('编辑书签');
        })
        this.Action('导入导出', () => this.bookFiles())
        this.Action('排序', () => this.choose('书签排序', ['默认顺序', '按名称', '最近浏览'],
          (index: number) => { this.bookSort = index; }))
        this.Action('清空', () => this.confirm('清空全部 ' + this.favorites.length + ' 条书签及其置顶信息？此操作无法撤销。',
          () => this.writeBooks([], '已清空书签')))
      } else if (this.panel === '历史') {
        this.Action('按时间清除', () => this.clearVisits())
      }
    }
  }

  private offlineList(): Copy[] {
    const data = this.copies.filter((item: Copy) => (!this.group || this.group === item.packId) &&
      (!this.directory || directoryOf(item.url) === this.directory) &&
      matches(item, this.query) && (!this.recentFirst || item.accessed > 0));
    return this.recentFirst ? data.sort((first: Copy, second: Copy) => second.accessed - first.accessed).slice(0, 100) : data;
  }

  private adjacent(tab: Page, offset: number): Copy | undefined {
    if (!tab.packId) { return undefined; }
    const siblings = this.copies.filter((item: Copy) => item.packId === tab.packId)
      .sort((first: Copy, second: Copy) => Number(first.id.split('-')[0]) - Number(second.id.split('-')[0]));
    const index = siblings.findIndex((item: Copy) => item.id === tab.offlineId);
    return index < 0 ? undefined : siblings[index + offset];
  }

  private directories(): string[] {
    return Array.from(new Set<string>(['', ...this.copies.filter((item: Copy) => item.packId === this.group)
      .map((item: Copy) => directoryOf(item.url))]));
  }

  private managePack(): void {
    const pack = this.group;
    const owner = this.copies.find((item: Copy) => item.packId === pack);
    if (owner) {
      this.open('管理资料包');
      this.group = pack;
      this.rename = owner.folder || '';
    }
  }

  private async deleteCopy(item: Copy): Promise<void> {
    try {
      await this.shelf.remove(this.lib, item.id);
      this.copies = this.shelf.items.slice();
      for (const tab of this.pages) {
        if (tab.offlineId === item.id) {
          tab.copy = undefined;
          tab.reading++;
          tab.offlineId = '';
          tab.home = true;
          tab.address = '';
          tab.title = '';
          this.activate(tab);
        }
        if (tab.trail.includes(item.id)) {
          const remaining = tab.trail.slice(0, tab.step + 1).filter((id: string) => id !== item.id);
          tab.step = remaining.length - 1;
          tab.trail = tab.trail.filter((id: string) => id !== item.id);
        }
      }
      this.saveTabs();
      if (!this.copies.some((entry: Copy) => entry.packId === this.group)) {
        this.group = '';
      }
      this.directory = '';
    } catch {
      this.toast('删除失败');
    }
  }

  @Builder
  private OfflineReader() {
    if (this.current.copy && !this.current.failed) {
      ForEach([this.current], (tab: Page) => {
        if (tab.copy) {
          Reader({ data: tab.copy, settings: $settings, initial: tab.offset, offline: true,
            previous: this.adjacent(tab, -1)?.title || '', next: this.adjacent(tab, 1)?.title || '',
            previousUrl: this.adjacent(tab, -1)?.url || '', nextUrl: this.adjacent(tab, 1)?.url || '',
            jump: (offset: number) => {
              const entry = this.adjacent(tab, offset);
              if (entry) { this.displayCopy(tab, entry); }
            },
            close: () => this.showShelf(tab.packId), change: () => this.saveSettings(),
            progress: (offset: number) => { tab.offset = offset; }, stopped: () => this.remember(tab),
            follow: (link: Link) => this.follow(link), original: () => {
              if (isLocalPage(tab.address)) {
                this.visit(tab.address, tab, true);
              } else {
                this.confirm('联网打开这篇文章的原网页？', () => this.visit(tab.address, tab, true));
              }
            } })
        }
      }, (tab: Page) => tab.id.toString() + ':' + tab.offlineId + ':' + tab.revision)
    } else if (this.current.failed) {
      Column({ space: 12 }) {
        Text('离线副本无法读取').fontColor(INK)
        this.Action('查看离线资料', () => this.showShelf())
      }.width('100%').height('100%').justifyContent(FlexAlign.Center).backgroundColor(PAPER)
    } else {
      LoadingProgress().width(34).height(34)
    }
  }

  @Builder
  private OfflineToolbar() {
    Row({ space: 4 }) {
      ToolButton({ icon: $r('app.media.nav_back'), label: '返回', wide: this.wide, dark: this.settings.dark,
        action: () => this.navigate(true) })
      ToolButton({ icon: $r('app.media.nav_forward'), label: '前进', wide: this.wide, dark: this.settings.dark,
        available: this.current.canGoForward(), action: () => this.navigate(false) })
      ToolButton({ icon: $r('app.media.nav_home'), label: '首页', wide: this.wide, dark: this.settings.dark,
        action: () => this.home() })
      Text(this.current.title).fontSize(14).fontColor(INK).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
        .layoutWeight(1).onClick(() => this.showShelf(this.current.packId))
      Button(this.pages.filter((tab: Page) => !tab.incognito).length.toString()).height(34).width(44)
        .fontColor(INK).backgroundColor(FIELD).accessibilityText('管理标签页').onClick(() => this.open('标签页'))
      ToolButton({ icon: $r('app.media.chrome_archive'), label: '离线目录', wide: this.wide, dark: this.settings.dark,
        action: () => this.showShelf(this.current.packId) })
    }.width('100%').padding({ left: 7, right: 7 }).height(52).backgroundColor(CARD)
  }

  @Builder
  private PackEditor() {
    if (this.panel === '收集网页') {
      this.Action('新建资料包', () => this.beginCollection())
      this.Hint('也可以继续收集到同一站点的已有资料包。')
      List({ space: 6 }) {
        ForEach(this.packs(collectionSite(this.current.address)), (item: Copy) => {
          ListItem() {
            Row() {
              this.Item(item.folder || '', collectionSite(item.url), () => this.beginCollection(item))
            }.backgroundColor(CARD).width('100%').borderRadius(14)
          }
        }, (item: Copy) => item.packId || '')
      }.width('100%').layoutWeight(1)
    } else {
      TextInput({ text: this.rename, placeholder: '资料包名称' }).fontColor(INK).backgroundColor(CARD)
        .maxLength(80).onChange((title: string) => { this.rename = title; })
      Row({ space: 9 }) {
        this.Action('移除资料包', () => this.confirm('移除资料包？其中的每篇文章将作为单页保留。',
          () => this.organize(this.group, '')))
        Blank()
        Button('保存名称').height(36).fontSize(14).backgroundColor(ACCENT).enabled(!!this.rename.trim())
          .onClick(() => this.organize(this.group, this.rename.trim()))
      }.width('100%')
    }
  }

  @Builder
  private ShelfFilters() {
    if (this.packs().length) {
      Scroll() {
        Row({ space: 6 }) {
          Button('全部').height(33).fontSize(14).backgroundColor(!this.group ? ACCENT : CARD)
            .fontColor(!this.group ? Color.White : INK).onClick(() => { this.group = ''; this.directory = ''; })
          ForEach(this.packs(), (item: Copy) => {
            Button(item.folder || collectionSite(item.url)).height(33).fontSize(14)
              .backgroundColor(this.group === item.packId ? ACCENT : CARD)
              .fontColor(this.group === item.packId ? Color.White : INK)
              .onClick(() => { this.group = item.packId || ''; this.directory = ''; })
          }, (item: Copy) => (item.packId || '') + item.folder)
        }
      }.scrollable(ScrollDirection.Horizontal).align(Alignment.Start).width('100%').height(37)
    }
    if (this.group && this.directories().length > 2) {
      Scroll() {
        Row({ space: 6 }) {
          ForEach(this.directories(), (path: string) => {
            Text(path || '全部目录').fontSize(14).fontColor(this.directory === path ? ACCENT : MUTED)
              .padding(7).onClick(() => { this.directory = path; })
          })
        }
      }.scrollable(ScrollDirection.Horizontal).align(Alignment.Start).width('100%').height(33)
    }
    Row({ space: 6 }) {
      Text(this.offlineList().length + ' 篇').fontColor(MUTED).fontSize(13).layoutWeight(1)
      if (this.group) {
        this.Action('管理资料包', () => this.managePack())
      }
      this.Action(this.recentFirst ? '查看全部' : '最近阅读', () => { this.recentFirst = !this.recentFirst; })
    }.width('100%')
  }

  @Builder
  private Shelf() {
    this.Search()
    if (!this.compactSearch()) {
      this.ShelfFilters()
    }
    if (!this.offlineList().length) {
      this.Hint(this.copies.length ? '没有匹配的文章' : '打开网页后长按菜单，选择「保存离线」或「开始收集」。')
    }
    List({ space: 7 }) {
      ForEach(this.offlineList(), (item: Copy) => {
        ListItem() {
          Row() {
            this.Item(item.title, (item.offset > 0 ? '继续阅读  ·  ' : '') +
              (item.folder || '单页') + '  ·  ' + displayAddress(item.url), () => this.readCopy(item))
            if (item.packId) {
              this.Action('移出', () => this.confirm('将此文移出资料包并保留单页？',
                () => this.organize(item.packId || '', '', item.id)))
            }
            ToolButton({ icon: $r('app.media.nav_close'), label: '删除副本', wide: false, dark: this.settings.dark,
              action: () => this.confirm('删除这篇离线副本？', () => this.deleteCopy(item)) })
          }.backgroundColor(CARD).borderRadius(14).width('100%')
        }
      }, (item: Copy) => item.id + item.revision + item.folder + item.offset.toString())
    }.width('100%').layoutWeight(1)
  }

  private downloadLocation(): void {
    if (this.current.incognito) { return; }
    const modes = ['仅保存到应用内', '下载时询问另存位置'];
    if (this.downloads.supportsFolder()) { modes.push('选择另存起始目录'); }
    if (this.downloadDir) { modes.push('忘记上次目录'); }
    this.choose('下载位置 · ' + (this.downloadDir || '系统默认目录'), modes, async (choice: number) => {
      if (modes[choice] === '忘记上次目录') {
        this.downloads.forgetDirectory();
        this.toast('已恢复系统默认目录');
        return;
      }
      if (modes[choice] === '选择另存起始目录' && !await this.downloads.chooseFolder()) { return; }
      this.settings.chooseDownload = choice !== 0;
      this.saveSettings();
      this.toast(choice ? '每次由系统确认另存位置，应用内保留原件' : '新下载只保存在应用内');
    });
  }

  private saveFilter(): void {
    this.filterGroup = this.group;
    const settings: DownloadFilter = { group: this.group, type: this.taskType, sort: this.taskSort };
    this.put('download-filter', JSON.stringify(settings));
    this.refreshTaskRows();
  }

  private async refreshTaskRows(): Promise<void> {
    const revision = ++this.filterRevision;
    if (this.panel !== '下载') {
      if (this.taskRows.length) { this.taskRows = []; }
      return;
    }
    if (this.tasks.length < 40) {
      this.taskRows = filterTasks(this.tasks, this.query, this.group, this.taskType, this.taskSort);
      return;
    }
    if (this.filtering) { return; }
    this.filtering = true;
    try {
      const ids = await taskpool.execute(filteredIds, this.tasks, this.query, this.group, this.taskType, this.taskSort) as string[];
      if (revision !== this.filterRevision || this.panel !== '下载') { return; }
      const rows = new Map<string, Transfer>();
      this.tasks.forEach((item: Transfer) => { rows.set(item.id, item); });
      const result: Transfer[] = [];
      ids.forEach((id: string) => {
        const entry = rows.get(id);
        if (entry) { result.push(entry); }
      });
      this.taskRows = result;
    } catch {
      if (revision === this.filterRevision) {
        this.taskRows = filterTasks(this.tasks, this.query, this.group, this.taskType, this.taskSort);
      }
    } finally {
      this.filtering = false;
      if (revision !== this.filterRevision && this.tasks.length >= 40 && this.panel === '下载') { this.refreshTaskRows(); }
    }
  }

  private markTask(id: string, selected: boolean): void {
    if (this.checked.includes(id) === selected) { return; }
    this.checked = selected ? [...this.checked, id] : this.checked.filter((key: string) => key !== id);
  }

  private removeTasks(ids: string[], files: boolean = false): void {
    const items = this.tasks.filter((entry: Transfer) => ids.includes(entry.id) && !running(entry) &&
      (files ? entry.status === '已完成' : !entry.hidden || entry.status !== '已完成'));
    if (!items.length) {
      this.toast(files ? '请选择已完成的文件' : '请先暂停并取消活动任务');
      return;
    }
    this.confirm(files ? '永久删除 ' + items.length + ' 个应用内文件及记录？另存的副本不受影响。' :
      '移除 ' + items.length + ' 条记录？已完成的文件可在「已存文件」找到。未完成的任务将无法续传。', () => {
      this.downloads.remove(items.map((entry: Transfer) => entry.id), files);
      this.checked = [];
    });
  }

  private offerMp4(item: Transfer): void {
    if (this.mp4Source) { this.toast('请等当前 MP4 生成完成'); return; }
    this.confirm('保留 TS 原件，在下载页生成 MP4 副本？需要约 ' + sizeText(item.received) +
      ' 可用空间。支持 H.264 视频，可带一条 AAC 音轨。', async () => {
      if (this.mp4Source) { return; }
      this.mp4Source = item.id;
      try { await this.downloads.makeMp4(item); }
      finally { this.mp4Source = ''; }
    });
  }

  private batchControl(pause: boolean): void {
    const items = this.tasks.filter((entry: Transfer) => this.checked.includes(entry.id) &&
      entry.status === (pause ? '下载中' : '已暂停'));
    if (!items.length) {
      this.toast('所选任务中没有可' + (pause ? '暂停' : '继续') + '的下载');
    }
    items.forEach((entry: Transfer) => this.downloads.control(entry, false));
  }

  @Builder
  private TaskActions(item: Transfer) {
    Scroll() {
      Row({ space: 6 }) {
        Checkbox().select(this.checked.includes(item.id)).onChange((selected: boolean) => this.markTask(item.id, selected))
        if (item.status === '等待重试') {
          this.Action('取消重试', () => this.downloads.cancelRetry(item))
        } else if (item.status === '正在取消') {
          Text('正在结束当前分片').fontSize(13).fontColor(MUTED)
        } else if (running(item)) {
          this.Action(item.status === '已暂停' ? '继续' : '暂停', () => this.downloads.control(item, false))
          this.Action('取消', () => this.confirm('取消这个下载？', () => this.downloads.control(item, true)))
        } else {
          if (item.status === '已完成') {
            if (['视频', '音频'].includes(fileType(item.name))) {
              this.Action('播放', () => this.playFile(item))
            }
            this.Action('另存', () => this.exportFile(item.label || item.name, this.downloads.path(item), false))
            if (item.hls && item.name.endsWith('.ts') && canIUse('SystemCapability.Multimedia.Media.Spliter') &&
              canIUse('SystemCapability.Multimedia.Media.Muxer')) {
              this.Action(this.mp4Source === item.id ? '生成中…' : '生成 MP4', () => this.offerMp4(item))
            }
            this.Action('重命名', () => { this.rename = item.label || item.name; this.renamingTask = item.id; })
            this.Action('删除文件', () => this.removeTasks([item.id], true))
          } else {
            if (item.checkpoint) {
              this.Action('尝试续传', () => this.downloads.restore(item))
            }
            if (item.url) {
              this.Action('重新下载', () => item.hls ? this.downloadMedia(item.url) : this.download(item.url))
            }
          }
          if (!item.hidden || item.status !== '已完成') {
            this.Action('移除记录', () => this.removeTasks([item.id]))
          }
        }
      }
    }.align(Alignment.Start).width('100%').height(40).scrollable(ScrollDirection.Horizontal)
  }

  @Builder
  private Transfers() {
    this.Search()
    if (!this.compactSearch()) {
      this.TransferFilters()
    }
    this.TransferResults()
  }

  @Builder
  private TransferFilters() {
    Row() {
      Row() { this.Groups(STATES) }.layoutWeight(1)
      ToolButton({ icon: $r('app.media.chrome_folder'), label: '下载位置', wide: this.wide, dark: this.settings.dark,
        action: () => this.downloadLocation() })
    }.width('100%')
    Scroll() {
      Row({ space: 6 }) {
        if (this.checked.length) {
          this.Action('取消 ' + this.checked.length, () => { this.checked = []; })
          this.Action('全选本页', () => { this.checked = this.taskRows.map((item: Transfer) => item.id); })
          this.Action('暂停', () => this.batchControl(true))
          this.Action('继续', () => this.batchControl(false))
          if (this.group !== '已存文件') {
            this.Action('移除记录', () => this.removeTasks(this.checked))
          }
          this.Action('删除文件', () => this.removeTasks(this.checked, true))
        } else {
          Text(this.taskRows.length + ' 项').fontSize(13).fontColor(MUTED)
          this.Action(TYPES[this.taskType] + ' ▾', () => {
            this.choose('文件类型', TYPES, (index: number) => { this.taskType = index; this.saveFilter(); })
          })
          this.Action(SORTS[this.taskSort] + ' ▾', () => {
            this.choose('排序方式', SORTS, (index: number) => { this.taskSort = index; this.saveFilter(); })
          })
          this.Action('清除筛选', () => { this.taskType = 0; this.group = ''; this.saveFilter(); })
          this.Action('重新检查文件', () => this.downloads.recheck())
          this.Action(this.settings.chooseDownload ? '另存位置 · ' + (this.downloadDir || '每次询问') :
            '存入应用内', () => this.downloadLocation())
        }
      }
    }.height(38).width('100%').scrollable(ScrollDirection.Horizontal).align(Alignment.Start)
  }

  @Builder
  private TransferResults() {
    if (this.renamingTask) {
      Row({ space: 6 }) {
        TextInput({ text: this.rename, placeholder: '文件名' }).maxLength(160).layoutWeight(1)
          .backgroundColor(CARD).fontColor(INK).onChange((name: string) => { this.rename = name; })
        this.Action('取消', () => { this.renamingTask = ''; })
        this.Action('保存', () => {
          const entry = this.tasks.find((item: Transfer) => item.id === this.renamingTask);
          if (entry && this.rename.trim()) {
            this.downloads.rename(entry, this.rename.trim());
            this.renamingTask = '';
          }
        })
      }.width('100%')
    }
    if (!this.taskRows.length) {
      this.Hint(this.group === '已存文件' ? '移除已完成的下载记录后，可在这里找到保留的文件。' :
        (this.tasks.length ? '没有匹配的下载' : (this.settings.chooseDownload ?
          '下载时选择另存位置，应用内保留原件。' : '文件保存在应用内。完成后点「另存」选择系统目录。')))
    }
    List({ space: 8 }) {
      ForEach(this.taskRows, (item: Transfer) => {
        ListItem() {
          Column({ space: 6 }) {
            Text(item.label || item.name).fontSize(16).maxLines(1).fontColor(INK).width('100%')
              .textOverflow({ overflow: TextOverflow.Ellipsis })
            Text(this.transferText(item)).fontSize(13).fontColor(MUTED).width('100%')
            if (item.error) {
              Text(item.error).fontSize(13).fontColor(MUTED).width('100%')
            }
            if (running(item) && item.segments) {
              Text('分片 ' + (item.parts || 0) + ' / ' + item.segments).fontSize(13).fontColor(MUTED).width('100%')
              Progress({ value: item.parts || 0, total: item.segments, type: ProgressType.Linear })
                .width('100%').color(ACCENT)
            } else if (running(item) && item.total > 0) {
              Progress({ value: item.received, total: item.total, type: ProgressType.Linear }).width('100%').color(ACCENT)
            }
            this.TaskActions(item)
          }.width('100%').padding(12).borderRadius(14).backgroundColor(this.checked.includes(item.id) ? CHOSEN : CARD)
          .parallelGesture(LongPressGesture().onAction(() => this.markTask(item.id, true)))
        }
      }, (item: Transfer) => [item.id, item.status, item.received, item.total, item.speed, item.parts, item.segments,
        item.checkpoint, item.name, item.label, item.error].join('|'))
    }.width('100%').layoutWeight(1)
  }

  private transferText(item: Transfer): string {
    if (item.status === '已完成') { return '已完成  ·  ' + sizeText(item.received); }
    let label = item.status + '  ·  ' + sizeText(item.received);
    if (item.total > 0) { label += ' / ' + sizeText(item.total); }
    if (item.status === '下载中' && item.speed > 0) { label += '  ·  ' + sizeText(item.speed) + '/s'; }
    return label;
  }

  @Builder
  private MediaList() {
    Row() {
      Text(this.current.media.length + ' 项  ·  当前标签').layoutWeight(1).fontSize(14).fontColor(MUTED)
      this.Action('重新查找', () => this.scan())
    }.width('100%')
    if (!this.current.media.length) {
      this.Hint('请返回页面播放视频或刷新后再查看。仅识别网页公开加载的媒体链接，受保护的视频请在原网页观看。')
    }
    List({ space: 8 }) {
      ForEach(this.current.media, (entry: MediaLink) => {
        ListItem() {
          Row({ space: 7 }) {
            this.Item(entry.url.split(/[?#]/)[0].split('/').pop() || '视频', this.mediaInfo(entry), () => this.play(entry.url))
            this.Action('播放', () => this.play(entry.url))
            if (!this.current.incognito && (!isHls(entry.url) || canRetain(entry.url))) {
              this.Action('下载', () => this.downloadMedia(entry.url))
            }
          }.width('100%').padding({ right: 9 }).backgroundColor(CARD).borderRadius(14)
        }
      }, (entry: MediaLink) => entry.url + ':' + entry.height + ':' + entry.duration)
    }.width('100%').layoutWeight(1)
  }

  private toggleDark(): void {
    this.settings.dark = !this.settings.dark;
    this.applyTheme();
    this.saveSettings();
  }

  private clearSite(): void {
    const origin = originOf(this.current.address);
    if (!origin || this.current.incognito) { return; }
    this.confirm('清除 ' + origin + ' 的网页本地存储？不会删除 Cookie、下载或离线文章。', () => {
      try {
        webview.WebStorage.deleteOrigin(origin);
        this.toast('已请求清除本站存储');
      } catch { this.toast('无法清除此站存储'); }
    });
  }

  private clearVisits(): void {
    this.clearFrom = this.panel;
    this.open('清除浏览记录');
  }

  private async removeSince(index: number): Promise<void> {
    if (this.clearing || this.current.incognito) { return; }
    this.clearing = true;
    const since = cutoff(index, Date.now());
    try {
      this.visits = this.visits.filter((item: Link) => (item.time || 0) < since);
      this.closed = this.closed.filter((item: Link) => (item.time || 0) < since);
      this.inputs = this.inputs.filter((item: Recent) => item.time < since);
      this.pages.forEach((tab: Page) => { tab.preview = ''; });
      const results = await Promise.all([
        this.lib.write('visits', JSON.stringify(this.visits)).then(() => true).catch(() => false),
        this.lib.write('inputs', JSON.stringify(this.inputs)).then(() => true).catch(() => false),
        this.previews.prune(this.favorites, since).then(() => true).catch(() => false),
        this.playback.clear(this.lib, since).then(() => true).catch(() => false)
      ]);
      this.pictureVersion++;
      this.toast(results.every((ok: boolean) => ok) ? '已清除所选时间内的记录' : '部分记录未能清除，请检查存储空间后重试');
      if (this.panel === '清除浏览记录') { this.onBackPress(); }
    } finally { this.clearing = false; }
  }

  private settingsFile(): void {
    this.choose('备份常规设置', ['鸿蒙版设置', '安卓版兼容设置（11 项）'], (index: number) => {
      this.backupOptions(index === 1);
    });
  }

  private async backupOptions(native: boolean): Promise<void> {
    try {
      const raw = await taskpool.execute(writeOptions, JSON.stringify(this.settings), native) as string;
      if (!this.current.incognito && this.panel === '设置') {
        await this.exportFile(native ? 'jian-android-settings.json' : 'jian-settings.json', raw);
      }
    } catch { this.toast('无法生成设置备份'); }
  }

  private async importSettings(): Promise<void> {
    try {
      const raw = await readSelectedText();
      if (!raw) { return; }
      const snapshot = JSON.stringify(this.settings);
      const parsed = await taskpool.execute(readOptions, raw, snapshot) as RestoredSettings;
      if (this.panel !== '设置' || this.current.incognito || JSON.stringify(this.settings) !== snapshot) { return; }
      if (parsed.skipped === -1) {
        this.confirm('用文件中的常规设置替换当前偏好？保留下载选项和首页内容。', () => this.replaceSettings(parsed.options));
      } else {
        if (!parsed.names.length) { this.toast('没有可迁移的常规设置'); return; }
        this.confirm('从安卓版迁移 ' + parsed.names.length + ' 项设置？\n' + parsed.names.join('、') +
          '\n跳过 ' + parsed.skipped + ' 项。其他偏好保持原样。', () => this.replaceSettings(parsed.options));
      }
    } catch { this.toast('备份格式、字段或取值不正确，已保留当前设置'); }
  }

  private async replaceSettings(options: Options): Promise<void> {
    try {
      options.chooseDownload = this.settings.chooseDownload;
      options.systemFill = this.settings.systemFill;
      await this.lib.write('settings', JSON.stringify(options));
      this.settings = options;
      this.scheduleUpdateCheck();
      this.applyTheme();
      this.applyTracking();
      this.pages.forEach((tab: Page) => this.applyFilter(tab));
      this.updateActivePages();
      this.saveTabs();
      this.toast('已恢复设置');
    } catch { this.toast('未能保存设置'); }
  }

  private applyTracking(): void {
    this.pages.forEach((tab: Page) => {
      if (tab.ready) {
        try {
          tab.controller.enableIntelligentTrackingPrevention(this.settings.tracking);
        } catch {}
      }
    });
  }

  @Builder
  private Switch(label: string, enabled: boolean, change: (v: boolean) => void) {
    Row() {
      Text(label).fontSize(16).fontColor(INK).layoutWeight(1)
      Toggle({ type: ToggleType.Switch, isOn: enabled }).selectedColor(ACCENT)
        .onChange((on: boolean) => { change(on); this.saveSettings(); })
    }.padding({ left: 14, right: 11 }).height(52).width('100%').backgroundColor(CARD).borderRadius(14)
  }

  @Builder
  private Settings() {
    Scroll() {
      Column({ space: 8 }) {
        Row() {
          Text('搜索引擎').fontColor(INK).layoutWeight(1)
          Button(this.engineName() + '  ›').backgroundColor(FIELD).fontColor(INK).height(36).fontSize(15)
            .onClick(() => this.chooseEngine())
        }.width('100%').backgroundColor(CARD).padding(12).borderRadius(14)
        Row() {
          this.Item('自定义搜索', this.start.search ? originOf(this.start.search) : '设置 HTTPS 搜索模板', () => this.open('自定义搜索'))
        }.width('100%').backgroundColor(CARD).borderRadius(14)
        if (!this.current.incognito) {
          Row() {
            this.Item('首页设置', '快捷方式、背景和新标签页', () => this.open('首页设置'))
          }.width('100%').backgroundColor(CARD).borderRadius(14)
          Row() {
            this.Item('站点设置', '管理单独设置过的网站', () => this.open('站点设置'))
          }.width('100%').backgroundColor(CARD).borderRadius(14)
        }
        Row({ space: 12 }) {
          Text('网页字号').fontColor(INK).layoutWeight(1)
          this.Action('−', () => { this.settings.zoom = Math.max(60, this.settings.zoom - 10); this.saveSettings(); })
          Text(this.settings.zoom + '%').fontColor(INK).fontSize(15)
          this.Action('＋', () => { this.settings.zoom = Math.min(200, this.settings.zoom + 10); this.saveSettings(); })
        }.width('100%').backgroundColor(CARD).padding(12).borderRadius(14)
        this.Switch('深色模式', this.settings.dark, (v: boolean) => { this.settings.dark = v; this.applyTheme(); })
        this.Switch('深色模式下加深浅色网页', this.settings.darkPages, (v: boolean) => { this.settings.darkPages = v; })
        this.Switch('手机地址栏置顶', this.settings.topBar, (v: boolean) => { this.settings.topBar = v; })
        this.Switch('宽屏地址栏置顶', this.settings.tabletTopBar, (v: boolean) => { this.settings.tabletTopBar = v; })
        this.Switch('首页显示快捷方式', this.settings.showShortcuts, (v: boolean) => { this.settings.showShortcuts = v; })
        this.Switch('地址栏显示书签和历史建议', this.settings.showSuggestions, (v: boolean) => { this.settings.showSuggestions = v; })
        this.Switch('后台标签休眠', this.settings.backgroundSleep, (v: boolean) => {
          this.settings.backgroundSleep = v;
          this.updateActivePages();
        })
        this.Switch('恢复普通标签', this.settings.restore, (v: boolean) => { this.settings.restore = v; this.saveTabs(); })
        this.Switch('记录浏览历史', this.settings.history, (v: boolean) => {
          this.settings.history = v;
          if (!v) { this.pages.forEach((tab: Page) => { tab.preview = ''; }); }
        })
        this.Switch('横滑底栏切换标签', this.settings.gesture, (v: boolean) => { this.settings.gesture = v; })
        Row() {
          this.Item('恢复默认菜单布局', '长按菜单图标后可拖动换位', () => {
            this.menuOrder = ORDER.slice();
            this.saveLayout();
            this.toast('菜单布局已恢复');
          })
        }.width('100%').backgroundColor(CARD).borderRadius(14)
        this.Switch('首页显示离线试读', this.settings.homeCard, (v: boolean) => { this.settings.homeCard = v; })
        this.Switch('加载网络图片', this.settings.images, (v: boolean) => { this.settings.images = v; })
        this.Switch('允许网页 JavaScript', this.settings.scripts, (v: boolean) => { this.settings.scripts = v; })
        this.Switch('安全模式（本次运行）', this.safety, (v: boolean) => {
          this.safety = v;
          this.scheduleUpdateCheck();
          this.pages.forEach((tab: Page) => this.applyFilter(tab));
          if (v) { this.pages.forEach((page: Page) => { this.stopCapture(page); page.preview = ''; }); }
          this.toast('刷新页面后应用脚本和弹窗限制');
        })
        this.Switch('智能跟踪防护', this.settings.tracking, (v: boolean) => {
          this.settings.tracking = v;
          this.applyTracking();
        })
        this.Switch('广告过滤', this.settings.block, (v: boolean) => {
          this.settings.block = v;
          this.pages.forEach((tab: Page) => this.applyFilter(tab));
        })
        if (!this.current.incognito) {
          Row() {
            this.Item('过滤规则', '自定义 ' + this.customDomains + ' 条 · 本次运行已拦截 ' + this.blocked + ' 次',
              () => this.open('过滤规则'))
          }.width('100%').backgroundColor(CARD).borderRadius(14)
          Row() {
            this.Item('下载位置', this.settings.chooseDownload ? '每次确认 · ' + (this.downloadDir || '系统默认目录') :
              '存入应用内，可在下载页另存', () => this.downloadLocation())
          }.width('100%').backgroundColor(CARD).borderRadius(14)
          this.Switch('普通 HTTPS 网页使用系统自动填充', this.settings.systemFill, (enabled: boolean) => {
            this.settings.systemFill = enabled;
            if (enabled) { this.toast('需设备支持并启用系统填充服务'); }
          })
          Row({ space: 8 }) {
            this.Action('备份设置', () => this.settingsFile())
            this.Action('恢复设置', () => this.importSettings())
            this.Action('清除数据', () => this.open('清除数据'))
          }.width('100%').padding({ top: 6 })
          Row() {
            this.Item('重置常规设置', '保留书签、下载位置、菜单顺序和离线资料',
              () => this.confirm('将常规设置恢复为默认值？', () => this.replaceSettings(new Options())))
          }.width('100%').backgroundColor(CARD).borderRadius(14)
        }
        Row() {
          this.Item('关于与使用指南', '简浏览器 ' + this.appVersion +
            (!this.current.incognito && this.hasUpdate() ? '  ·  有新版本' : '  ·  OpenHarmony'), () => this.open('关于与使用指南'))
        }.width('100%').backgroundColor(CARD).borderRadius(14)
      }.width('100%').padding({ bottom: 18 })
    }.width('100%').layoutWeight(1)
  }

  @Builder
  private More() {
    Scroll() {
      Column({ space: 8 }) {
        if (this.panel === '清除浏览记录') {
          this.Hint('一并清除所选时间内的浏览历史、最近输入、最近关闭、播放进度和书签预览。保留书签、离线文章和下载。')
          ForEach(RANGES, (title: string, index: number) => {
            Row() {
              this.Item(title, '', () => this.confirm('清除「' + title + '」的浏览记录？此操作无法撤销。',
                () => this.removeSince(index)))
            }.enabled(!this.clearing).width('100%').backgroundColor(CARD).borderRadius(14)
          })
        } else if (this.panel === '清除数据') {
          Row() {
            this.Item('清除浏览记录', '按时间清除历史、输入记录、最近关闭、播放进度和书签预览', () => this.clearVisits())
          }.width('100%').backgroundColor(CARD).borderRadius(14)
          Row() {
            this.Item('清除网页缓存', '保留已保存的离线资料和下载文件', () => this.confirm('清除网页缓存？', () => {
              try {
                this.current.controller.removeCache(true);
                this.toast('已请求清除缓存');
              } catch { this.toast('清除失败'); }
            }))
          }.width('100%').backgroundColor(CARD).borderRadius(14)
          Row() {
            this.Item('清除会话 Cookie', '部分网站可能退出登录，保留持久 Cookie', () => this.confirm('清除普通网页的会话 Cookie？', () => {
              webview.WebCookieManager.clearSessionCookie().then(() => this.toast('会话 Cookie 已清除'))
                .catch(() => this.toast('会话 Cookie 清除失败'));
            }))
          }.width('100%').backgroundColor(CARD).borderRadius(14)
          Row() {
            this.Item('清除 Cookie 与网站数据', '可能退出已登录的网站', () => this.confirm('将清除普通标签的网站数据，是否继续？', () => {
              try {
                webview.WebCookieManager.clearAllCookiesSync(false);
                webview.WebStorage.deleteAllData(false);
                this.toast('已请求清除网站数据');
              } catch { this.toast('网站数据未完全清除'); }
            }))
          }.width('100%').backgroundColor(CARD).borderRadius(14)
        } else if (this.panel === '过滤规则') {
          this.Hint('内置域名过滤会阻止匹配的网页子资源，不阻止你直接访问主网页。设备支持时同时使用 ArkWeb 广告过滤。')
          this.Hint('可导入每行一个域名、Hosts 拦截条目或形如 ||ads.example.org^ 的规则。域名包含其子域名。带条件、例外和元素隐藏规则会跳过。')
          this.Hint('当前已添加 ' + this.customDomains + ' 条自定义域名。文件上限 4 MB，最多 3 万条。')
          Row({ space: 8 }) {
            this.Action('导入域名', () => this.importRules())
            if (this.customDomains) {
              this.Action('清除自定义规则', () => this.confirm('清除全部自定义过滤域名？', () => this.installRules([])))
            }
          }.width('100%')
        } else if (this.panel === '站点设置') {
          this.Hint('在「网页工具 → 网页信息」单独设置网站。规则仅用于协议、主机和端口都相同的普通网页。')
          if (!this.sites.length) { this.Hint('目前没有单独设置的网站') }
          ForEach(this.sites, (rule: SiteRule) => {
            Row() {
              this.Item(rule.origin, (rule.noScripts ? '禁用脚本  ' : '') + (rule.noImages ? '禁用图片  ' : '') +
                (rule.noPopups ? '禁用弹窗  ' : '') + (rule.exemptAds ? '广告过滤例外  ' : '') +
                (rule.blockSensors ? '禁用设备权限  ' : '') + (rule.blockFill ? '禁用系统填充' : ''), () => this.siteMenu(rule.origin))
              this.Action('重置', () => this.changeSite(rule.origin, 4))
            }.width('100%').padding({ right: 8 }).backgroundColor(CARD).borderRadius(14)
          }, (rule: SiteRule) => JSON.stringify(rule))
          this.Hint('用户脚本 · ' + this.siteScripts.length + ' 个网站。打开普通 HTTPS 网页，在「网页信息」里添加。只在手动确认后运行。')
          ForEach(this.siteScripts, (entry: SiteScript) => {
            Row() {
              this.Item(entry.origin, '编辑本站脚本', () => this.editScript(entry.origin))
            }.width('100%').backgroundColor(CARD).borderRadius(14)
          }, (entry: SiteScript) => entry.origin)
        } else if (this.panel === '用户脚本') {
          Text(this.scriptOrigin).fontColor(INK).fontSize(16).width('100%').fontWeight(FontWeight.Medium)
          Text('仅支持普通 JavaScript。脚本可读取网页内容，请勿运行来源不明的代码。')
            .fontColor(MUTED).fontSize(13).lineHeight(20).width('100%')
          TextArea({ text: this.scriptDraft, placeholder: '例如 document.body.style.fontSize = "18px"' })
            .height(158).width('100%').fontSize(14).fontFamily('monospace').backgroundColor(CARD)
            .fontColor(INK).maxLength(SCRIPT_LENGTH).enableAutoFill(false)
            .onChange((value: string) => { this.scriptDraft = value; })
          Flex({ wrap: FlexWrap.Wrap, space: { main: LengthMetrics.vp(6), cross: LengthMetrics.vp(6) } }) {
            this.Action('从文件载入', () => {
              if (this.scriptDraft) { this.confirm('替换编辑区里的脚本？保存后才会修改本机记录。', () => this.importScript()); }
              else { this.importScript(); }
            })
            this.Action('保存', () => this.saveScript(false))
            if (this.scriptOrigin === scriptSite(this.current.address) && this.allowScripts(this.current) && this.webReady()) {
              Button('运行一次').height(35).fontSize(14).backgroundColor(ACCENT).onClick(() => this.runScript())
            }
            if (this.siteScripts.some((entry: SiteScript) => entry.origin === this.scriptOrigin)) {
              this.Action('删除', () => this.confirm('删除本站的用户脚本？', () => this.saveScript(true)))
            }
          }.width('100%')
          this.Hint('每个网站可保存一个脚本。关闭会放弃未保存的修改。脚本不会随设置备份导出。运行后本页暂停系统自动填充，重新加载网页后恢复。')
        } else if (this.panel === '网页信息') {
          Text(this.current.title).fontSize(21).fontColor(INK).width('100%').fontWeight(FontWeight.Medium)
          Text(displayAddress(this.current.address)).fontSize(15).fontColor(MUTED).width('100%').copyOption(CopyOptions.LocalDevice)
          this.Hint(this.current.address.startsWith('https://') ? 'HTTPS 连接' :
            (isLocalPage(this.current.address) ? '内置离线页' : 'HTTP 明文连接'))
          this.Hint(this.filterEnabled(this.current) ?
            (this.current.nativeFilter ? 'ArkWeb 和域名过滤' : '域名过滤') + ' · 该页已拦截 ' + this.current.blocked + ' 次' :
            '当前网页未启用广告过滤')
          if (!this.current.incognito) {
            if (isWebUrl(this.current.address)) {
              Row() {
                this.Item('本站设置', this.ruleFor(this.current) ? '已单独设置，点击修改' : originOf(this.current.address),
                  () => this.siteMenu(originOf(this.current.address)))
                if (this.ruleFor(this.current)) {
                  this.Action('重置', () => this.changeSite(originOf(this.current.address), 4))
                }
              }.width('100%').backgroundColor(CARD).borderRadius(14)
              if (scriptSite(this.current.address)) {
                Row() {
                  this.Item('用户脚本', '编辑、保存或在本站运行一次', () => this.editScript(scriptSite(this.current.address)))
                }.width('100%').backgroundColor(CARD).borderRadius(14)
              }
              Row({ space: 8 }) {
                this.Action('复制网址', () => this.copyLink(this.current.address))
                this.Action('添加到首页', () => this.editShortcut(-1, this.current.address, this.current.title))
              }.width('100%')
            }
            if (this.current.accessingMedia) {
              this.Action('停止相机和麦克风', () => this.stopCapture(this.current))
            }
            if (isWebUrl(this.current.address)) {
              this.Action('清除此站本地存储', () => this.clearSite())
            }
            this.Action('保存为 PDF', () => this.exportPdf())
          }
          this.Action('打开设置', () => this.open('设置'))
        } else {
          Image($r('app.media.app_icon')).width(62).height(62).borderRadius(16)
          Text('简浏览器  ' + this.appVersion).fontColor(INK).fontSize(21).fontWeight(FontWeight.Bold)
          Text('OpenHarmony  ·  ArkWeb').fontColor(MUTED).fontSize(14)
          if (!this.current.incognito) {
            Text(this.updateLabel()).fontSize(14).fontColor(this.hasUpdate() ? ACCENT : MUTED).textAlign(TextAlign.Center)
            Row({ space: 8 }) {
              Button('检查更新').height(38).fontSize(15).backgroundColor(ACCENT)
                .enabled(!this.checkingUpdate && this.appCode > 0).onClick(() => this.checkUpdate(true))
              Button(this.hasUpdate() ? '查看新版 HAP' : 'GitHub 发布页').height(38).fontSize(15)
                .fontColor(INK).backgroundColor(FIELD).enabled(!!this.appVersion).onClick(() => this.viewRelease())
            }
            this.Switch('每天自动检查更新', this.settings.autoUpdateCheck, (on: boolean) => {
              this.settings.autoUpdateCheck = on;
              this.scheduleUpdateCheck();
            })
          }
          Button('新手教程').height(40).backgroundColor(ACCENT).onClick(() => this.open('新手教程'))
          this.Hint('点地址栏左侧切换搜索引擎。长按标签数字新建标签，横滑工具栏切换。')
          this.Hint('键盘可用 Ctrl+L 定位地址栏，Ctrl+T 新建，Ctrl+W 关闭，Ctrl+Shift+T 恢复，Ctrl+Tab 切换。Ctrl+F 查找，Ctrl+B 打开书签，Ctrl+H 历史，Ctrl+J 下载。')
          this.Hint('长按菜单打开网页工具。可在当前页查找、阅读、保存离线副本或查找视频。')
          this.Hint('播放时可在「字幕」载入 UTF-8 的 SRT 或 WebVTT 文件。音轨和画质按片源显示。点画中画小窗的关闭或还原按钮可回到播放器。')
          this.Hint('开始收集后，同一标签的同源页面会按站点保存。可拖动浮条，点「停止」结束收集。')
          this.Hint('无痕标签不会出现在恢复列表中。无痕模式无法隐藏网络连接。')
          this.Action('打开项目主页', () => this.newPage(this.current.incognito, PROJECT_URL))
        }
      }.width('100%').padding({ top: 10, bottom: 14 })
    }.width('100%').layoutWeight(1)
  }

  @Builder
  private Panel() {
    if (this.panel === '阅读' && this.article) {
      ForEach([this.article], (data: Article) => {
        Reader({ data: data, settings: $settings, initial: 0, offline: false,
          close: () => this.open(''), change: () => this.saveSettings(), save: () => this.capture(true),
          follow: (link: Link) => this.visit(link.url) })
      }, (data: Article) => data.url)
    } else {
      Column({ space: 9 }) {
        if (this.panel === '标签页' && this.viewHeight >= 480) { this.TrayGrip() }
        if ((this.panel !== '播放' || !this.videoExpanded) && (this.panel !== '标签页' || this.viewHeight >= 480)) {
          Row() {
            Text(this.panel).fontSize(22).fontWeight(FontWeight.Bold).fontColor(INK).layoutWeight(1)
            ToolButton({ icon: $r('app.media.nav_close'), label: '关闭', wide: this.wide, dark: this.settings.dark,
              action: () => this.onBackPress() })
          }.height(49).width('100%').padding({ left: 6 })
        }
        if (this.panel === '当前标签的历史') {
          List({ space: 7 }) {
            ForEach(this.tabHistory, (entry: HistoryStep) => {
              ListItem() {
                Row() {
                  this.Item((entry.current ? '当前  ·  ' : '') + entry.title, displayAddress(entry.address),
                    () => this.jumpTo(entry))
                }.width('100%').borderRadius(14).backgroundColor(entry.current ? CHOSEN : CARD)
              }
            }, (entry: HistoryStep) => entry.index.toString())
          }.width('100%').layoutWeight(1)
        } else if (this.panel === '标签页') {
          this.Tabs()
        } else if (this.panel === '书签' || this.panel === '历史' || this.panel === '最近关闭') {
          this.LibraryList()
        } else if (this.panel === '编辑书签') {
          this.BookEditor()
        } else if (this.panel === '收集网页' || this.panel === '管理资料包') {
          this.PackEditor()
        } else if (this.panel === '离线资料') {
          this.Shelf()
        } else if (this.panel === '下载') {
          this.Transfers()
        } else if (this.panel === '视频资源') {
          this.MediaList()
        } else if (this.panel === '播放') {
          if (this.videoLegacy) {
            MediaPlayer({ source: this.video, resumeAt: this.videoStart, recordId: this.videoKey,
              record: (key: string, seconds: number, duration: number) => this.playback.update(this.lib, key, seconds, duration)
            }).layoutWeight(1)
          } else {
            NativePlayer({ source: this.video, resumeAt: this.videoStart, recordId: this.videoKey,
              pipActive: $videoPip,
              record: (key: string, seconds: number, duration: number) => this.playback.update(this.lib, key, seconds, duration),
              expanded: this.videoExpanded, expand: () => { this.videoExpanded = !this.videoExpanded; },
              notice: (message: string) => this.toast(message),
              fallback: (seconds: number) => {
                this.videoStart = seconds;
                this.videoExpanded = false;
                this.videoLegacy = true;
              }
            }).layoutWeight(1)
          }
        } else if (this.panel === '翻译') {
          Translator({ source: this.translation, copyText: (value: string) => this.copy(value),
            canRead: this.webReady() && !this.current.incognito && this.allowScripts(this.current) && !this.safety &&
              (isLocalPage(this.current.address) || canRetain(this.current.address)),
            readText: () => this.translationBody() }).layoutWeight(1)
        } else if (this.panel === '新手教程') {
          Practice().layoutWeight(1)
        } else if (this.panel === '首页设置' || this.panel === '编辑快捷方式' || this.panel === '自定义搜索') {
          this.HomeSettings()
        } else if (this.panel === '设置') {
          this.Settings()
        } else {
          this.More()
        }
      }.width(this.panel === '翻译' ? Math.min(this.viewWidth - 16, 560) : '100%')
      .height(this.panel === '翻译' ? Math.min(this.viewHeight - 32, 480) :
        (this.panel === '标签页' ? this.trayHeight() : '100%'))
      .borderRadius(this.panel === '翻译' || this.panel === '标签页' ? 18 : 0).clip(true)
      .margin({ bottom: this.panel === '翻译' ? 12 : 0 })
      .padding(this.panel === '播放' && this.videoExpanded ? 0 : { left: 13, right: 13, bottom: 10 }).backgroundColor(PAPER)
    }
  }

  build() {
    Stack({ alignContent: Alignment.Bottom }) {
      Column() {
        if (this.viewWidth >= 680 && this.viewHeight >= 510 && !this.fullscreen && !this.chromeHidden && !this.busy) {
          this.TabStrip()
        }
        if (this.atTop() && !this.fullscreen && !this.chromeHidden && !this.busy) {
          this.Toolbar()
          this.ProgressLine()
        }
        Stack() {
          ForEach(this.pages.filter((entry: Page) => entry.active), (tab: Page) => {
            this.BrowserView(tab)
          }, (tab: Page) => tab.id.toString())
          if (this.floating && !this.panel && !this.fullscreen && !this.current.incognito) {
            this.FloatBar()
          }
          if (this.busy) {
            LoadingProgress().width(34).height(34)
          } else if (this.current.home) {
            this.StartPage()
          } else if (this.current.offlineId) {
            this.OfflineReader()
          } else if (this.current.failed) {
            Column({ space: 14 }) {
              Text('暂时打不开这个网页').fontSize(22).fontColor(INK).fontWeight(FontWeight.Bold)
              Text('请检查网址和网络连接。').fontSize(15).fontColor(MUTED)
              Button('重试').fontSize(16).backgroundColor(ACCENT).onClick(() => this.visit(this.current.address))
            }.width('100%').height('100%').justifyContent(FlexAlign.Center).backgroundColor(PAPER)
          }
          if (this.swipeToward && !this.panel && !this.fullscreen) { this.SwipePreview() }
        }.width('100%').layoutWeight(1)
        if (this.current.sniffing && this.current.media.length && this.webReady() && !this.current.trail.length &&
          !this.fullscreen && !this.chromeHidden && !this.editing && !this.finding) {
          Row({ space: 6 }) {
            Text('视频资源  ·  ' + this.current.media.length + ' 项').fontSize(14).fontColor(INK).layoutWeight(1)
              .onClick(() => this.scan())
            this.Action('查看资源', () => this.scan())
            this.Action('停止', () => { this.current.sniffing = false; this.current.media = []; })
          }.width('100%').backgroundColor(CHOSEN).padding({ left: 12, right: 9, top: 3, bottom: 3 })
        } else if (!this.collecting && this.current.trail.length && !this.current.home && !this.current.offlineId &&
          !this.fullscreen && !this.chromeHidden && !this.editing) {
          Row({ space: 7 }) {
            Text('原网页').fontSize(13).fontColor(INK).layoutWeight(1)
            this.Action('切回离线', () => this.offlineAgain())
            this.Action('保存 / 更新', () => this.capture(true))
          }.width('100%').backgroundColor(CHOSEN).padding({ left: 12, right: 9, top: 3, bottom: 3 })
        }
        if (!this.atTop() && !this.fullscreen && !this.chromeHidden && !this.busy) {
          this.ProgressLine()
          if (this.current.offlineId && !this.current.home) {
            this.OfflineToolbar()
          } else {
            this.Toolbar()
          }
        }
      }.width('100%').height('100%').backgroundColor(CARD)
      if (this.collecting && !this.panel && !this.fullscreen && !this.editing && !this.finding) {
        Row({ space: 6 }) {
          Text((this.current.id === this.collecting && !this.current.home && !this.current.offlineId &&
            collectionSite(this.current.address) === this.pack ? '正在收集' : '收集已暂停') +
            '  ·  ' + this.copies.filter((item: Copy) => item.packId === this.packId).length + ' 篇')
            .fontColor(INK).fontSize(13).layoutWeight(1).textAlign(TextAlign.Center).height(38)
            .gesture(PanGesture().onActionStart(() => {
              this.originX = this.collectX;
              this.originY = this.collectY;
            }).onActionUpdate((event) => {
              this.collectX = Math.max(0, Math.min(this.originX + event.offsetX, this.viewWidth - 194));
              this.collectY = Math.max(0, Math.min(this.originY + event.offsetY, this.viewHeight - 110));
            }))
          Button('停止').fontSize(13).height(30).fontColor(Color.White).backgroundColor(ACCENT).onClick(() => this.collect())
        }.width(194).height(40).padding({ right: 5 }).borderRadius(20).backgroundColor(CHOSEN)
        .position({ x: this.collectX, y: this.collectY + (this.atTop() ? 60 : 0) })
      }
      if (this.editing && this.settings.showSuggestions && !this.current.incognito && this.suggestions.length) {
        Column() {
          ForEach(this.suggestions, (item: Link) => {
            Row() {
              this.Item(item.title, item.url || '最近输入', () => {
                if (!item.url) { this.draft = item.title; this.submit(); return; }
                if (this.favorites.some((v: Link) => v.url === item.url)) {
                  this.newPage(false, item.url);
                } else {
                  this.visit(item.url);
                }
              })
              if (!item.url) {
                ToolButton({ icon: $r('app.media.nav_close'), label: '删除最近输入', wide: false, dark: this.settings.dark,
                  action: () => {
                    this.inputs = this.inputs.filter((entry: Recent) => entry.input !== item.title);
                    this.editAddress(this.draft);
                    this.put('inputs', JSON.stringify(this.inputs));
                  } })
              }
            }.height(55).width('100%')
          }, (item: Link) => item.url || 'input:' + item.title)
        }.width('96%').constraintSize({ maxWidth: 660 }).backgroundColor(CARD).borderRadius(15)
        .position({ x: (this.viewWidth - Math.min(this.viewWidth * 0.96, 660)) / 2,
          y: this.atTop() ? (this.viewWidth >= 680 && this.viewHeight >= 510 ? 115 : 63) :
            Math.max(0, this.viewHeight - 63 - 55 * this.suggestions.length) }).shadow({ radius: 12, color: '#24294055', offsetY: 2 })
      }
      if (this.panel === '菜单' || this.panel === '网页工具') {
        this.Menu()
      } else if (this.panel) {
        if (this.panel === '翻译' || this.panel === '标签页') {
          Column().width('100%').height('100%').backgroundColor('#50233950').onClick(() => this.open(''))
        }
        this.Panel()
      }
    }.width('100%').height('100%')
    .focusable(true).onKeyEvent((e: KeyEvent) => this.handleKeys(e))
    .onAreaChange((_old, area) => {
      this.viewWidth = Number(area.width);
      this.viewHeight = Number(area.height);
      this.collectX = Math.max(0, Math.min(this.collectX, this.viewWidth - 194));
      this.collectY = Math.max(0, Math.min(this.collectY, this.viewHeight - 110));
      this.floatX = Math.max(0, Math.min(this.floatX, this.viewWidth - this.floatWidth()));
      this.floatY = Math.max(0, Math.min(this.floatY, this.viewHeight - this.floatHeight() - 108));
      this.wide = Number(area.width) >= 540;
      this.compact = Number(area.width) < 370;
    })
  }
}

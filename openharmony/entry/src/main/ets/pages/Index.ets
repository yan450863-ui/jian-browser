import { webview } from '@kit.ArkWeb';
import { preferences } from '@kit.ArkData';
import { ConfigurationConstant } from '@kit.AbilityKit';
import { pasteboard } from '@kit.BasicServicesKit';
import { util } from '@kit.ArkTS';
import { picker } from '@kit.CoreFileKit';
import { GUIDE, LAKE, ENGINES, destination, displayAddress, isLocalPage, isWebUrl, originOf, canRetain } from '../model/Address';
import { Library, Link, Copy, Article, Session, Options, matches, restoreLink, validLink, bookmarkHtml,
  parseBookmarks, readSelectedText, saveFile } from '../model/Library';
import { Archive, extract, decodeResult } from '../model/Archive';
import { Downloads, Transfer, sizeText, running } from '../model/Downloads';
import { Reader, MediaPlayer, Translator } from './Tools';

const INK: Resource = $r('app.color.ink');
const MUTED: Resource = $r('app.color.muted');
const PAPER: Resource = $r('app.color.paper');
const CARD: Resource = $r('app.color.card');
const FIELD: Resource = $r('app.color.field');
const CHOSEN: Resource = $r('app.color.chosen');
const ACCENT: Resource = $r('app.color.accent');
const LIMIT: number = 12;
const DESKTOP: string = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36';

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
  pending: string = '';
  parent: number = 0;
  active: boolean = false;
  desktop: boolean = false;
  defaultUA: string = '';
  sniffing: boolean = false;
  media: string[] = [];
  selected: string = '';
  delegate?: webview.WebDownloadDelegate;
  handler?: ControllerHandler;
  generation: number = 0;

  constructor(id: number, incognito: boolean = false) {
    this.incognito = incognito;
    this.id = id;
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


@Entry
@Component
struct Index {
  @State private current: Page = new Page(1);
  @State private pages: Page[] = [];
  @State private panel: string = '';
  @State private busy: boolean = true;
  @State private editing: boolean = false;
  @State private draft: string = '';
  @State private favorites: Link[] = [];
  @State private visits: Link[] = [];
  @State private closed: Link[] = [];
  @State private settings: Options = new Options();
  @State private wide: boolean = false;
  @State private compact: boolean = false;
  @State private privateList: boolean = false;
  @State private query: string = '';
  @State private group: string = '';
  @State private editURL: string = '';
  @State private editTitle: string = '';
  @State private editFolder: string = '';
  @State private finding: boolean = false;
  @State private count: string = '';
  @State private collecting: number = 0;
  @State private pack: string = '';
  @State private copies: Copy[] = [];
  @State private article: Article | undefined = undefined;
  @State private pageId: string = '';
  @State private progress: number = 0;
  @State private recentFirst: boolean = false;
  @State private translation: string = '';
  @State private tasks: Transfer[] = [];
  @State private sortSize: boolean = false;
  @State private checked: string[] = [];
  @State private video: string = '';
  @State private fullscreen: boolean = false;
  @State private chromeHidden: boolean = false;
  @State private blocked: number = 0;
  @State private menuPage: number = 0;
  private fsHandler?: FullScreenExitHandler;
  private nextId: number = 2;
  private lib: Library = new Library();
  private shelf: Archive = new Archive();
  private extraction: string = '';
  private input: TextInputController = new TextInputController();
  private articleStack: string[] = [];
  private inForeground: boolean = true;
  private savingBook: boolean = false;
  private selectionId: TextMenuItemId = TextMenuItemId.of('jian_translate');
  private downloads: Downloads = new Downloads(this.lib,
    (rows: Transfer[]) => { this.tasks = rows; }, (message: string) => this.toast(message),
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
    const ctx = this.getUIContext().getHostContext();
    if (!ctx) {
      throw new Error('context');
    }
    this.lib.dir = ctx.filesDir;
    this.extraction = util.TextDecoder.create('utf-8').decodeWithStream(
      ctx.resourceManager.getRawFileContentSync('extract.js'));
    try {
      const raw = await this.lib.read('settings');
      if (raw) {
        this.settings = this.parseSettings(raw);
      }
    } catch {
      this.lib.lock('settings');
      this.toast('设置异常，已使用临时默认值');
    }
    this.applyTheme();
    try {
      const raw = await this.lib.read('bookmarks');
      const data = raw || preferences.getPreferencesSync(ctx, { name: 'jian_bookmarks' }).getSync('links', '[]') as string;
      const links = JSON.parse(data) as Link[];
      if (!Array.isArray(links) || !links.every(validLink)) {
        throw new Error('invalid bookmarks');
      }
      this.favorites = links;
    } catch {
      this.lib.lock('bookmarks');
      this.toast('书签读取失败，已保护原文件');
    }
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
      await this.downloads.load();
    } catch {
      this.lib.lock('downloads');
      this.toast('下载记录读取失败');
    }
    if (this.settings.restore) {
      try {
        const saved = await this.lib.read('session');
        if (saved) {
          const state = JSON.parse(saved) as Session;
          const tabs = state.tabs.filter(restoreLink).slice(0, LIMIT);
          if (tabs.length) {
            this.pages = tabs.map((item: Link) => {
              const page = new Page(this.nextId++);
              page.pending = item.url;
              page.address = item.url;
              page.title = item.title;
              page.home = !item.url;
              return page;
            });
            this.current = this.pages[state.selected] || this.pages[0];
          }
        }
      } catch {
        this.toast('上次的标签无法恢复');
      }
    }
    this.current.active = true;
    if (!this.pages.length) {
      this.pages = [this.current];
    }
    this.busy = false;
  }

  private parseSettings(raw: string): Options {
    const s = JSON.parse(raw) as Options;
    if (!s || !Number.isInteger(s.engine) || s.engine < 0 || s.engine >= ENGINES.length ||
      !Number.isInteger(s.zoom) || s.zoom < 60 || s.zoom > 200 || !Number.isInteger(s.font) ||
      s.font < 14 || s.font > 32 || ![0, 1, 2].includes(s.paper) ||
      ![s.serif, s.dark, s.restore, s.images, s.scripts, s.tracking, s.block, s.history, s.gesture, s.homeCard]
        .every((v: boolean) => typeof v === 'boolean')) {
      throw new Error('invalid settings');
    }
    return s;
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
    if (this.busy) {
      return;
    }
    const normal = this.pages.filter((tab: Page) => !tab.incognito);
    const tabs = normal.map((tab: Page) => {
      const keep = !tab.home && (isLocalPage(tab.address) || canRetain(tab.address));
      const link: Link = { title: keep ? tab.title : '', url: keep ? tab.address : '' };
      return link;
    });
    const state: Session = { tabs: this.settings.restore ? tabs : [],
      selected: Math.max(0, normal.findIndex((tab: Page) => tab.id === this.current.id)) };
    this.put('session', JSON.stringify(state));
  }

  onPageHide(): void {
    this.inForeground = false;
    this.saveTabs();
    this.remember();
  }

  onPageShow(): void {
    this.inForeground = true;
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

  private toast(message: string): void {
    try {
      this.getUIContext().getPromptAction().showToast({ message: message, duration: 1800 });
    } catch {
      console.warn('JianBrowser: could not display notification');
    }
  }

  private closeInput(): void {
    this.editing = false;
    this.input.stopEditing();
  }

  private isSaved(): boolean {
    return this.favorites.some((item: Link) => item.url === this.current.address);
  }


  private async writeBooks(links: Link[], message: string): Promise<void> {
    if (this.savingBook) {
      this.toast('书签正在保存');
      return;
    }
    this.savingBook = true;
    try {
      await this.lib.write('bookmarks', JSON.stringify(links));
      this.favorites = links;
      this.toast(message);
    } catch {
      this.toast('未能保存，原书签已保留');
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
    const item: Link = { title: tab.title.slice(0, 180) || tab.address, url: tab.address, folder: '' };
    this.writeBooks([item, ...this.favorites], '已添加书签');
  }

  private editBook(link: Link): void {
    const item = this.favorites.find((f: Link) => f.url === link.url);
    if (item) {
      this.editTitle = item.title;
      this.editURL = item.url;
      this.editFolder = item.folder || '';
      this.open('编辑书签');
    }
  }

  private async importBooks(): Promise<void> {
    try {
      const raw = await readSelectedText();
      if (!raw) {
        return;
      }
      const additions = parseBookmarks(raw, this.favorites);
      if (additions.length === 0) {
        this.toast('没有可新增的网页书签');
        return;
      }
      this.confirm('合并 ' + additions.length + ' 条书签？已有网址会保留。', () => {
        this.writeBooks([...this.favorites, ...additions], '已导入书签');
      });
    } catch {
      this.toast('无法导入，请选择 8 MB 以内的 HTML 书签文件');
    }
  }

  private async exportFile(name: string, source: string, plain: boolean = true): Promise<void> {
    try {
      if (await saveFile(name, source, plain)) {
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
    if (this.current.incognito && ['历史', '书签', '下载', '离线资料', '最近关闭', '收集网页'].includes(name)) {
      this.toast('请切换到普通标签查看');
      return;
    }
    if (this.panel === '阅读' && name !== '阅读') {
      this.remember();
    }
    if (this.editing) {
      this.closeInput();
    }
    if (this.finding) {
      this.stopFind();
    }
    this.query = '';
    this.group = '';
    this.checked = [];
    this.menuPage = 0;
    this.chromeHidden = false;
    if (name === '标签页') {
      this.privateList = this.current.incognito;
    }
    if (name !== '阅读') {
      this.article = undefined;
      this.pageId = '';
      this.articleStack = [];
    }
    if (name !== '翻译') {
      this.translation = '';
    }
    if (name !== '播放') {
      this.video = '';
    }
    this.panel = name;
  }

  private visit(url: string, tab: Page = this.current): void {
    if (!isWebUrl(url) && !isLocalPage(url)) {
      return;
    }
    if (tab.id === this.current.id) {
      this.open('');
    }
    tab.home = false;
    tab.failed = false;
    tab.address = url;
    tab.title = '';
    tab.progress = 4;
    if (!tab.ready) {
      tab.pending = url;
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

  private submit(): void {
    const url = destination(this.draft, this.settings.engine);
    if (url) {
      this.visit(url);
    } else {
      this.toast('请输入有效网址或搜索词');
    }
  }

  private changePage(tab: Page): void {
    this.open('');
    if (tab.incognito) {
      this.collecting = 0;
    }
    tab.active = true;
    this.current = tab;
    this.saveTabs();
  }

  private newPage(incognito: boolean = this.current.incognito, url: string = '', background: boolean = false,
    handler?: ControllerHandler): void {
    if (this.pages.length >= LIMIT) {
      this.toast('最多打开 12 个标签，请先关闭一个');
      return;
    }
    const tab = new Page(this.nextId++, incognito);
    tab.address = url;
    tab.pending = url;
    tab.home = !url && !handler;
    tab.handler = handler;
    tab.parent = this.current.id;
    this.pages.push(tab);
    if (!background) {
      this.changePage(tab);
    } else {
      tab.active = true;
      this.toast('已在后台打开');
      this.saveTabs();
    }
  }

  private removePage(tab: Page): void {
    const index = this.pages.findIndex((p: Page) => p.id === tab.id);
    if (index < 0) {
      return;
    }
    if (tab.id === this.collecting) {
      this.collecting = 0;
    }
    if (!tab.incognito && !tab.home && (canRetain(tab.address) || isLocalPage(tab.address))) {
      const item: Link = { title: tab.title || displayAddress(tab.address), url: tab.address };
      this.closed = [item, ...this.closed].slice(0, 20);
    }
    const tray = this.panel === '标签页';
    this.pages.splice(index, 1);
    if (this.pages.length === 0) {
      this.newPage(false);
    } else if (this.current.id === tab.id) {
      const same = this.pages.filter((p: Page) => p.incognito === tab.incognito);
      const next = same.find((p: Page) => p.id === tab.parent) || same[same.length - 1];
      if (next) {
        this.changePage(next);
      } else if (tab.incognito) {
        this.changePage(this.pages[0]);
      } else {
        this.newPage(false);
      }
    }
    if (tray) {
      this.open('标签页');
    }
    this.saveTabs();
  }

  private cycle(step: number): void {
    const same = this.pages.filter((p: Page) => p.incognito === this.current.incognito);
    const index = same.findIndex((p: Page) => p.id === this.current.id);
    if (same[index + step]) {
      this.changePage(same[index + step]);
    }
  }

  private home(): void {
    this.open('');
    this.current.home = true;
    this.saveTabs();
  }

  private navigate(back: boolean): void {
    const tab = this.current;
    this.closeInput();
    if (tab.home) {
      if (!back && tab.address) {
        tab.home = false;
        this.saveTabs();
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


  private webReady(): boolean {
    return !this.current.home && this.current.ready && !this.current.failed && !!this.current.address;
  }

  private attach(tab: Page): void {
    tab.ready = true;
    try {
      tab.defaultUA = tab.controller.getUserAgent();
      tab.controller.enableIntelligentTrackingPrevention(this.settings.tracking);
    } catch {}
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
    if (!address || address === 'about:blank' || !this.pages.some((p: Page) => p.id === tab.id)) {
      return;
    }
    tab.progress = 100;
    tab.updateHistory();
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
    }
    if (this.collecting === tab.id && !tab.home && this.current.id === tab.id &&
      this.inForeground && this.pack === originOf(address) && canRetain(address)) {
      this.capture(true, true);
    }
  }

  private intercept(request: WebResourceRequest): boolean {
    const url = request.getRequestUrl();
    if (!request.isMainFrame()) {
      if (this.settings.block &&
        /^https?:\/\/(?:[\w-]+\.)*(?:doubleclick\.net|googlesyndication\.com|google-analytics\.com|adservice\.google\.com|ads\.yahoo\.com|cpro\.baidu\.com|hm\.baidu\.com|pos\.baidu\.com|pagead2\.googlesyndication\.com)(?:[/:]|$)/i.test(url)) {
        this.blocked++;
        return true;
      }
      return false;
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
    const saved = tab.selected;
    let text = '';
    try {
      text = decodeResult(await tab.controller.runJavaScript(
        'String(window.getSelection()).trim().slice(0,1500)'));
    } catch {}
    if (this.current.id === tab.id) {
      this.translation = (text || saved).slice(0, 1500);
      tab.selected = '';
      this.open('翻译');
    }
  }

  private async capture(save: boolean, automatic: boolean = false): Promise<void> {
    const tab = this.current;
    if (!this.webReady() || (tab.incognito && save) || !this.settings.scripts ||
      (!canRetain(tab.address) && !isLocalPage(tab.address))) {
      if (!automatic) {
        this.toast('当前页面暂不支持提取正文');
      }
      return;
    }
    const gen = tab.generation;
    const address = tab.address;
    const folder = isLocalPage(address) ? '沿途' : originOf(address);
    try {
      const article = await extract(tab.controller, this.extraction, address);
      if (tab.id !== this.current.id || gen !== tab.generation || tab.address !== address ||
        tab.home || !this.inForeground || (automatic && (this.collecting !== tab.id || this.pack !== folder))) {
        return;
      }
      if (save) {
        await this.shelf.save(this.lib, article, folder);
        this.copies = this.shelf.items.slice();
        if (!automatic) {
          this.open('');
          this.toast('已保存到离线资料');
        }
      } else {
        this.article = article;
        this.pageId = '';
        this.progress = 0;
        this.open('阅读');
      }
    } catch {
      if (!automatic) {
        this.toast('无法提取正文，请检查页面内容、表单和存储空间');
      }
    }
  }

  private collect(): void {
    if (this.collecting) {
      this.collecting = 0;
      this.open('');
      this.toast('已停止收集');
    } else if (!this.webReady() || this.current.incognito || !canRetain(this.current.address) || !this.settings.scripts) {
      this.toast('请先在普通标签打开可阅读的网页');
    } else {
      this.pack = originOf(this.current.address);
      this.collecting = this.current.id;
      this.open('');
      this.capture(true);
    }
  }

  private remember(): void {
    if (this.pageId) {
      this.shelf.progress(this.lib, this.pageId, this.progress).then(() => {
        this.copies = this.shelf.items.slice();
      }).catch(() => this.toast('阅读进度保存失败'));
    }
  }

  private async readCopy(item: Copy, follow: boolean = false): Promise<void> {
    if (this.current.incognito) {
      return;
    }
    try {
      const article = await this.shelf.read(this.lib, item);
      if (this.current.incognito) {
        return;
      }
      if (follow && this.pageId) {
        this.remember();
        this.articleStack.push(this.pageId);
      }
      this.article = article;
      this.pageId = item.id;
      this.progress = item.offset;
      this.open('阅读');
      this.remember();
    } catch {
      this.toast('无法读取该离线副本');
    }
  }

  private follow(link: Link): void {
    const source = this.copies.find((row: Copy) => row.id === this.pageId);
    const next = this.copies.find((row: Copy) => row.url === link.url && row.folder === source?.folder);
    if (source && next) {
      this.readCopy(next, true);
    } else {
      this.confirm('将联网打开原网页，是否继续？', () => this.newPage(this.current.incognito, link.url));
    }
  }

  private closeReader(): void {
    const previous = this.articleStack.pop();
    const item = this.copies.find((copy: Copy) => copy.id === previous);
    if (item) {
      this.remember();
      this.readCopy(item);
    } else {
      this.open(this.pageId ? '离线资料' : '');
    }
  }

  private addMedia(tab: Page, url: string): void {
    if (tab.sniffing && tab.media.length < 60 && url.length < 4096 && isWebUrl(url) &&
      /\.(mp4|m4v|webm|mov|m3u8|mp3|aac|ogg|wav)(?:$|[?#])/i.test(url) && !tab.media.includes(url)) {
      tab.media = [url, ...tab.media];
    }
  }

  private async scan(): Promise<void> {
    const tab = this.current;
    if (!this.webReady()) {
      this.toast('请先打开网页');
      return;
    }
    tab.sniffing = true;
    const gen = tab.generation;
    try {
      const data = decodeResult(await tab.controller.runJavaScript(
        "JSON.stringify(Array.from(document.querySelectorAll('video,audio,source,a[href]')).slice(0,250).map(e=>e.currentSrc||e.src||e.href||'').filter(u=>/^https?:/.test(u)&&u.length<4096))"));
      if (gen === tab.generation) {
        (JSON.parse(data) as string[]).forEach((url: string) => this.addMedia(tab, url));
      }
    } catch {}
    if (this.current.id === tab.id) {
      this.open('视频资源');
    }
  }

  private play(url: string): void {
    if (isWebUrl(url)) {
      try {
        this.current.controller.pauseAllMedia();
      } catch {}
      this.video = url;
      this.open('播放');
    }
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

  private async chooseFiles(result: FileSelectorResult): Promise<void> {
    try {
      const paths = await new picker.DocumentViewPicker().select();
      result.handleFileList(paths);
    } catch {
      result.handleFileList([]);
    }
  }

  onBackPress(): boolean {
    if (this.fullscreen) {
      this.fsHandler?.exitFullScreen();
      this.fullscreen = false;
    } else if (this.chromeHidden) {
      this.chromeHidden = false;
    } else if (this.editing) {
      this.closeInput();
    } else if (this.finding) {
      this.stopFind();
    } else if (this.panel === '阅读') {
      this.closeReader();
    } else if (this.panel === '编辑书签') {
      this.open('书签');
    } else if (this.panel === '播放') {
      this.open('视频资源');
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
    Web({ src: 'about:blank', controller: tab.controller, incognitoMode: tab.incognito })
      .width('100%').height('100%')
      .visibility(this.current.id === tab.id && !this.current.home && !this.current.failed &&
        (!this.panel || this.panel === '菜单' || this.panel === '网页工具') ? Visibility.Visible : Visibility.Hidden)
      .javaScriptAccess(this.settings.scripts || isLocalPage(tab.address))
      .domStorageAccess(!tab.incognito)
      .enableAutoFill(false)
      .fileAccess(false)
      .mixedMode(MixedMode.None)
      .zoomAccess(true)
      .textZoomRatio(this.settings.zoom)
      .onlineImageAccess(this.settings.images)
      .darkMode(this.settings.dark ? WebDarkMode.On : WebDarkMode.Off)
      .forceDarkAccess(this.settings.dark)
      .multiWindowAccess(true)
      .onWindowNew((event) => {
        if (event && event.isUserTrigger && tab.id === this.current.id &&
          (!event.targetUrl || event.targetUrl === 'about:blank' || isWebUrl(event.targetUrl))) {
          this.newPage(tab.incognito, '', false, event.handler);
        }
      })
      .onWindowExit(() => { if (tab.parent) { this.removePage(tab); } })
      .onControllerAttached(() => this.attach(tab))
      .onLoadIntercept((event) => event ? this.intercept(event.data) : false)
      .onPageBegin((event) => {
        if (event && event.url !== 'about:blank') {
          tab.generation++;
          tab.failed = false;
          tab.address = event.url;
          tab.title = '';
          tab.selected = '';
          tab.media = [];
          tab.progress = 5;
        }
      })
      .onProgressChange((event) => {
        if (event && !tab.failed) {
          tab.progress = event.newProgress;
        }
      })
      .onTitleReceive((event) => {
        if (event && event.title !== 'about:blank') {
          tab.title = event.title.slice(0, 180);
        }
      })
      .onPageEnd((event) => { if (event) { this.finished(tab, event.url); } })
      .onRefreshAccessedHistory((event) => {
        if (event && event.isMainFrame !== false && isWebUrl(event.url)) {
          tab.address = event.url;
          tab.updateHistory();
        }
      })
      .onErrorReceive((event) => {
        if (event && event.request.isMainFrame() && event.error.getErrorCode() !== -3) {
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
      .onResourceLoad((event) => { if (tab.sniffing && event) { this.addMedia(tab, event.url); } })
      .onTextSelectionChange((value: string) => { tab.selected = value.slice(0, 1500); })
      .editMenuOptions(this.selection)
      .onShowFileSelector((event) => {
        if (!event || this.current.id !== tab.id) {
          return false;
        }
        this.chooseFiles(event.result);
        return true;
      })
      .onFullScreenEnter((event) => {
        this.fsHandler = event.handler;
        this.fullscreen = true;
      })
      .onFullScreenExit(() => { this.fullscreen = false; })
      .onRenderExited(() => { tab.failed = true; tab.progress = 100; })
  }

  @Builder
  private Shortcut(letter: string, label: string, tint: string, link: string) {
    Column({ space: 7 }) {
      Text(letter).fontSize(20).fontWeight(FontWeight.Bold).fontColor(this.settings.dark ? INK : tint)
        .width(46).height(46).borderRadius(15).backgroundColor(CARD)
        .textAlign(TextAlign.Center)
      Text(label).fontSize(13).fontColor(INK)
    }
    .width('23%').padding({ top: 4, bottom: 4 })
    .onClick(() => this.visit(link))
  }

  @Builder
  private StartPage() {
    Scroll() {
      Column() {
        Row({ space: 12 }) {
          Image($r('app.media.app_icon')).width(48).height(48).borderRadius(13)
          Text(this.current.incognito ? '无痕浏览' : '简浏览器').fontSize(28).fontWeight(FontWeight.Bold).fontColor(INK)
        }.margin({ top: this.wide ? 22 : 65, bottom: 22 })

        Row() {
          this.Shortcut('必', '必应', '#058581', 'https://cn.bing.com/')
          this.Shortcut('百', '百度', '#384ED2', 'https://www.baidu.com/')
          this.Shortcut('G', 'GitHub', '#232D3D', 'https://github.com/yan450863-ui/jian-browser')
          this.Shortcut('鸿', '开源鸿蒙', '#39658F', 'https://www.openharmony.cn/')
        }.justifyContent(FlexAlign.SpaceBetween).width('100%')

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
          ForEach(this.favorites.slice(0, 5), (item: Link) => {
            Row({ space: 10 }) {
              Image($r('app.media.nav_bookmark_saved')).width(20).height(20)
              Column({ space: 3 }) {
                Text(item.title).fontSize(15).fontColor(INK).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
                Text(item.url).fontSize(12).fontColor(MUTED).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
              }.alignItems(HorizontalAlign.Start).layoutWeight(1)
            }.width('100%').padding(12).borderRadius(12).margin({ bottom: 6 })
            .backgroundColor(CARD).onClick(() => this.newPage(false, item.url))
          }, (item: Link) => item.url + item.title)
        }
      }.width('90%').constraintSize({ maxWidth: 540 }).padding({ bottom: 24 })
    }.width('100%').height('100%').align(Alignment.Top).backgroundColor(PAPER)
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
            available: !this.current.home, action: () => this.navigate(true) })
          if (this.wide || this.current.canGoForward()) {
            ToolButton({ icon: $r('app.media.nav_forward'), label: '前进', wide: this.wide, dark: this.settings.dark,
              available: this.current.canGoForward(), action: () => this.navigate(false), hold: () => this.open('网页工具') })
          }
          if (!this.compact || !this.current.canGoForward()) {
            ToolButton({ icon: $r('app.media.nav_home'), label: '首页', wide: this.wide, dark: this.settings.dark,
              action: () => this.home(), hold: () => this.open('网页工具') })
          }
        }
        Row() {
          if (this.editing || this.current.home) {
            Text(ENGINES[this.settings.engine].slice(0, 1)).fontSize(16).fontWeight(FontWeight.Bold)
              .height(36).width(32).textAlign(TextAlign.Center).fontColor(INK)
              .onClick(() => { this.settings.engine = (this.settings.engine + 1) % ENGINES.length;
                this.saveSettings(); this.toast(ENGINES[this.settings.engine]); })
          }
          TextInput({ text: this.editing ? this.draft : (this.current.home ? '' : displayAddress(this.current.address)),
            placeholder: this.editing ? ENGINES[this.settings.engine] + '搜索或输入网址' : '搜索或输入网址',
            controller: this.input })
            .layoutWeight(1).height(40).fontSize(15).fontColor(INK).placeholderColor(MUTED)
            .backgroundColor(Color.Transparent).padding({ left: 6, right: 3 })
            .enterKeyType(EnterKeyType.Go).maxLength(4096).selectAll(true)
            .onFocus(() => {
              this.draft = this.current.home || isLocalPage(this.current.address) ? '' : this.current.address;
              this.editing = true;
            })
            .onChange((text: string) => { this.draft = text; }).onSubmit(() => this.submit())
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
    .parallelGesture(PanGesture({ direction: PanDirection.Horizontal, distance: 35 }).onActionEnd((e) => {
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
    }.width('25%').height(71).justifyContent(FlexAlign.Center).borderRadius(12)
    .opacity(available ? 1 : 0.35).enabled(available).onClick(action)
  }

  @Builder
  private Menu() {
    Stack({ alignContent: Alignment.Bottom }) {
      Column().width('100%').height('100%').backgroundColor('#52203950').onClick(() => this.open(''))
      Column() {
        Row() {
          Text(this.panel === '网页工具' || this.menuPage === 1 ? '网页工具' :
            (this.current.incognito ? '无痕浏览' : '简浏览器')).fontSize(17).fontWeight(FontWeight.Medium)
            .fontColor(INK).layoutWeight(1)
          if (this.panel === '菜单') {
            Text(this.menuPage === 0 ? '网页工具  ›' : '‹  常用').fontSize(14).fontColor(MUTED).padding(12)
              .onClick(() => { this.menuPage = 1 - this.menuPage; })
          }
          ToolButton({ icon: $r('app.media.nav_close'), label: '收起', wide: this.wide, dark: this.settings.dark,
            action: () => this.open('') })
        }.width('100%').height(48).padding({ left: 16, right: 3 })
        if (this.panel === '菜单' && this.menuPage === 0) {
          Row() {
            this.Tile($r('app.media.chrome_bookmark'), '书签', () => this.open('书签'), !this.current.incognito)
            this.Tile($r('app.media.chrome_history'), '历史', () => this.open('历史'), !this.current.incognito)
            this.Tile($r('app.media.chrome_download'), '下载', () => this.open('下载'), !this.current.incognito)
            this.Tile($r('app.media.chrome_archive'), '离线资料', () => this.open('离线资料'), !this.current.incognito)
          }.width('100%')
          Row() {
            this.Tile($r('app.media.nav_add'), '新建标签', () => this.newPage(false))
            this.Tile($r('app.media.chrome_private'), '新建无痕', () => this.newPage(true))
            this.Tile($r('app.media.nav_bookmark_saved'), this.isSaved() ? '编辑书签' : '添加书签',
              () => { this.open(''); this.toggleFavorite(); }, this.webReady() && !this.current.incognito && isWebUrl(this.current.address))
            this.Tile($r('app.media.chrome_toolbox'), '网页工具', () => { this.menuPage = 1; })
          }.width('100%')
          Row() {
            this.Tile($r('app.media.nav_reload'), this.current.progress < 100 ? '停止' : '刷新',
              () => { this.open(''); this.reloadOrStop(); }, !this.current.home)
            this.Tile($r('app.media.chrome_night'), this.settings.dark ? '浅色模式' : '深色模式',
              () => { this.open(''); this.toggleDark(); })
            this.Tile($r('app.media.chrome_clean'), '清除数据', () => this.open('清除数据'), !this.current.incognito)
            this.Tile($r('app.media.chrome_settings'), '设置', () => this.open('设置'))
          }.width('100%')
        } else {
          Row() {
            this.Tile($r('app.media.chrome_reader'), '阅读模式', () => this.capture(false), this.webReady())
            this.Tile($r('app.media.chrome_save'), '保存离线', () => this.capture(true), this.webReady() && !this.current.incognito)
            this.Tile($r('app.media.chrome_site_offline'), this.collecting ? '停止收集' : '开始收集',
              () => this.collect(), !this.current.incognito && (this.webReady() || !!this.collecting))
            this.Tile($r('app.media.chrome_translate'), '选词翻译', () => this.openTranslation())
          }.width('100%')
          Row() {
            this.Tile($r('app.media.chrome_search'), '页内查找', () => this.startFind(), this.webReady())
            this.Tile($r('app.media.chrome_share'), '复制网址',
              () => { this.copy(this.current.address); this.open(''); }, this.webReady() && isWebUrl(this.current.address))
            this.Tile($r('app.media.chrome_desktop'), this.current.desktop ? '手机版' : '电脑版', () => this.desktop())
            this.Tile($r('app.media.chrome_fullscreen'), '全屏浏览',
              () => { this.open(''); this.chromeHidden = true; }, this.webReady())
          }.width('100%')
          Row() {
            this.Tile($r('app.media.chrome_advanced_video'), '视频资源', () => this.scan(), this.webReady())
            this.Tile($r('app.media.chrome_sniffer'), this.current.sniffing ? '停止嗅探' : '开启嗅探', () => {
              this.current.sniffing = !this.current.sniffing;
              if (!this.current.sniffing) { this.current.media = []; }
              this.open('');
              this.toast(this.current.sniffing ? '已开启，请播放视频或刷新' : '已停止嗅探');
            })
            this.Tile($r('app.media.chrome_font'), '网页字号', () => this.open('设置'))
            this.Tile($r('app.media.chrome_info'), '网页信息', () => this.open('网页信息'), this.webReady())
          }.width('100%')
        }
      }.width('96%').constraintSize({ maxWidth: 526 }).padding({ left: 6, right: 6, bottom: 12 })
      .margin({ bottom: 9 }).borderRadius(24).backgroundColor(CARD)
      .parallelGesture(PanGesture({ direction: PanDirection.Horizontal }).onActionEnd((e) => {
        if (this.panel === '菜单' && Math.abs(e.offsetX) > 25) {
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
      .fontColor(INK).backgroundColor(CARD).cancelButton({ style: CancelButtonStyle.INPUT })
      .onChange((text: string) => { this.query = text; })
  }

  private visibleTabs(): Page[] {
    return this.pages.filter((t: Page) => t.incognito === this.privateList &&
      (t.title + t.address + (t.home ? '首页' : '')).toLowerCase().includes(this.query.trim().toLowerCase()));
  }

  @Builder
  private Tabs() {
    Row({ space: 8 }) {
      ForEach([false, true], (incognito: boolean) => {
        Button(incognito ? '无痕' : '普通').fontSize(14).height(35)
          .backgroundColor(this.privateList === incognito ? ACCENT : CARD)
          .fontColor(this.privateList === incognito ? Color.White : INK)
          .onClick(() => { this.privateList = incognito; this.query = ''; })
      })
      Blank()
      if (!this.privateList && !this.current.incognito && this.closed.length) {
        this.Action('最近关闭', () => this.open('最近关闭'))
      }
      Button('新建').fontSize(14).backgroundColor(ACCENT).height(35).onClick(() => this.newPage(this.privateList))
    }.width('100%')
    if (this.pages.length > 3) {
      this.Search()
    }
    if (this.visibleTabs().length === 0) {
      this.Hint('没有匹配的标签页')
    }
    List({ space: 8 }) {
      ForEach(this.visibleTabs(), (item: Page) => {
        ListItem() {
          Row() {
            this.Item(item.home ? '首页' : (item.title || displayAddress(item.address)),
              item.home ? (item.incognito ? '无痕浏览' : '简浏览器') : displayAddress(item.address),
              () => this.changePage(item))
            ToolButton({ icon: $r('app.media.nav_close'), label: '关闭此标签', wide: this.wide, dark: this.settings.dark,
              action: () => this.removePage(item) })
          }.width('100%').borderRadius(16).backgroundColor(item.id === this.current.id ? CHOSEN : CARD)
        }
      }, (item: Page) => item.id.toString() + item.address + item.title + item.home.toString())
    }.width('100%').layoutWeight(1)
    if (this.visibleTabs().length > 1) {
      this.Action('关闭列表中的标签', () => this.confirm('关闭当前列表中的所有标签？', () => {
        const list = this.visibleTabs();
        list.forEach((item: Page) => this.removePage(item));
        this.open('');
      }))
    }
  }

  private libraryRows(): Link[] {
    const data = this.panel === '书签' ? this.favorites : (this.panel === '历史' ? this.visits : this.closed);
    return data.filter((item: Link) => (!this.group || item.folder === this.group) && matches(item, this.query));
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
            .onClick(() => { this.group = v; })
        }, (v: string) => v)
      }
    }.width('100%').height(38).scrollable(ScrollDirection.Horizontal).align(Alignment.Start)
  }

  @Builder
  private BookEditor() {
    TextInput({ text: this.editTitle, placeholder: '书签名称' }).maxLength(180).fontColor(INK)
      .backgroundColor(CARD).onChange((text: string) => { this.editTitle = text; })
    TextInput({ text: this.editFolder, placeholder: '文件夹名称，留空放在根目录' }).maxLength(90).fontColor(INK)
      .backgroundColor(CARD).onChange((text: string) => { this.editFolder = text; })
    Text(this.editURL).fontColor(MUTED).fontSize(13).maxLines(2).width('100%')
    Row({ space: 8 }) {
      this.Action('移除书签', () => this.confirm('移除这条书签？', () => {
        this.writeBooks(this.favorites.filter((f: Link) => f.url !== this.editURL), '已移除书签');
        this.open('书签');
      }))
      Blank()
      Button('保存').fontSize(15).backgroundColor(ACCENT).onClick(() => {
        const item: Link = { url: this.editURL, title: this.editTitle.trim() || this.editURL, folder: this.editFolder.trim() };
        this.writeBooks(this.favorites.map((f: Link) => f.url === item.url ? item : f), '书签已更新');
        this.open('书签');
      })
    }.width('100%')
  }

  private bookOptions(item: Link): void {
    this.getUIContext().getPromptAction().showActionMenu({ title: item.title, buttons: [
      { text: '当前标签打开', color: '#3579BA' }, { text: '后台打开', color: '#3579BA' },
      { text: '编辑书签', color: '#3579BA' }, { text: '复制网址', color: '#3579BA' }
    ] }).then((result) => {
      if (result.index === 0) { this.visit(item.url); }
      if (result.index === 1) { this.newPage(false, item.url, true); }
      if (result.index === 2) { this.editBook(item); }
      if (result.index === 3) { this.copy(item.url); }
    }).catch(() => {});
  }

  @Builder
  private LibraryList() {
    this.Search()
    if (this.panel === '书签' && this.folders().length > 1) {
      this.Groups(this.folders())
    }
    if (!this.libraryRows().length) {
      this.Hint(this.query ? '没有匹配的记录' : '这里还没有记录')
    }
    List({ space: 7 }) {
      ForEach(this.libraryRows(), (item: Link) => {
        ListItem() {
          Row() {
            this.Item(item.title, (item.folder ? item.folder + '  ·  ' : '') + displayAddress(item.url),
              () => this.newPage(false, item.url))
            if (this.panel === '书签') {
              this.Action('更多', () => this.bookOptions(item))
            } else {
              ToolButton({ icon: $r('app.media.nav_close'), label: '移除', wide: false, dark: this.settings.dark,
                action: () => {
                  if (this.panel === '历史') {
                    this.visits = this.visits.filter((v: Link) => v.url !== item.url);
                    this.put('visits', JSON.stringify(this.visits));
                  } else {
                    this.closed = this.closed.filter((v: Link) => v.url !== item.url);
                  }
                } })
            }
          }.width('100%').padding({ right: 7 }).borderRadius(15).backgroundColor(CARD)
        }
      }, (item: Link, i: number) => item.url + item.title + item.folder + i)
    }.width('100%').layoutWeight(1)
    Row({ space: 8 }) {
      if (this.panel === '书签') {
        this.Action('导入 HTML', () => this.importBooks())
        this.Action('导出 HTML', () => this.exportFile('jian-bookmarks.html', bookmarkHtml(this.favorites)))
      } else if (this.panel === '历史') {
        this.Action('清空浏览历史', () => this.clearVisits())
      }
    }
  }

  private offlineList(): Copy[] {
    const data = this.copies.filter((item: Copy) => (!this.group || this.group === item.folder) &&
      matches(item, this.query) && (!this.recentFirst || item.accessed > 0));
    return this.recentFirst ? data.sort((a: Copy, b: Copy) => b.accessed - a.accessed) : data;
  }

  @Builder
  private Shelf() {
    this.Search()
    this.Groups(this.folders())
    Row() {
      Text(this.offlineList().length + ' 篇').fontColor(MUTED).fontSize(13).layoutWeight(1)
      Button(this.recentFirst ? '查看全部' : '最近阅读').height(32).fontColor(INK).backgroundColor(CARD)
        .fontSize(14).onClick(() => { this.recentFirst = !this.recentFirst; })
    }.width('100%')
    if (!this.offlineList().length) {
      this.Hint('打开网页后长按菜单，选择「保存离线」或「开始收集」。')
    }
    List({ space: 7 }) {
      ForEach(this.offlineList(), (item: Copy) => {
        ListItem() {
          Row() {
            this.Item(item.title, (item.offset > 0 ? '继续阅读  ·  ' : '') + displayAddress(item.url),
              () => this.readCopy(item))
            ToolButton({ icon: $r('app.media.nav_close'), label: '删除副本', wide: false, dark: this.settings.dark,
              action: () => this.confirm('删除这篇离线副本？', () => {
                this.shelf.remove(this.lib, item.id).then(() => { this.copies = this.shelf.items.slice(); })
                  .catch(() => this.toast('删除失败'));
              }) })
          }.backgroundColor(CARD).borderRadius(14).width('100%')
        }
      }, (item: Copy) => item.id + item.offset.toString())
    }.width('100%').layoutWeight(1)
  }

  private visibleTasks(): Transfer[] {
    const rows = this.tasks.filter((r: Transfer) => (r.name + r.url).toLowerCase().includes(this.query.toLowerCase()) &&
      (!this.group || (this.group === '进行中' && running(r)) || (this.group === '已完成' && r.status === '已完成') ||
        (this.group === '其他' && !running(r) && r.status !== '已完成')));
    return this.sortSize ? rows.sort((a: Transfer, b: Transfer) => b.total - a.total) : rows;
  }

  private removeTasks(ids: string[]): void {
    this.confirm('移除 ' + ids.length + ' 条记录？下载文件将保留。', () => {
      this.downloads.remove(ids);
      this.checked = [];
    });
  }

  @Builder
  private Transfers() {
    this.Search()
    this.Groups(['', '进行中', '已完成', '其他'])
    Row({ space: 4 }) {
      Text(this.visibleTasks().length + ' 项').fontSize(14).fontColor(MUTED).layoutWeight(1)
      if (this.checked.length > 0) {
        this.Action('移除所选', () => this.removeTasks(this.checked))
      }
      Button(this.sortSize ? '按时间' : '按大小').fontSize(14).height(33).fontColor(INK)
        .backgroundColor(CARD).onClick(() => { this.sortSize = !this.sortSize; })
      this.Action('重置', () => { this.sortSize = false; this.query = ''; this.group = ''; this.checked = []; })
    }.width('100%')
    if (this.tasks.length === 0) {
      this.Hint('下载的文件保存在应用内。完成后点「另存」选择系统目录。')
    }
    List({ space: 8 }) {
      ForEach(this.visibleTasks(), (item: Transfer) => {
        ListItem() {
          Column({ space: 6 }) {
            Text(item.name).fontSize(16).maxLines(1).fontColor(INK).width('100%')
            Text(item.status + '  ·  ' + sizeText(item.received) + ' / ' + sizeText(item.total) +
              (item.speed > 0 ? '  ·  ' + sizeText(item.speed) + '/s' : '')).fontSize(13).fontColor(MUTED).width('100%')
            Row({ space: 6 }) {
              if (running(item)) {
                this.Action(item.status === '已暂停' ? '继续' : '暂停', () => this.downloads.control(item, false))
                this.Action('取消', () => this.confirm('取消这个下载？', () => this.downloads.control(item, true)))
              } else {
                Checkbox().select(this.checked.includes(item.id)).onChange((v: boolean) => {
                  this.checked = this.checked.filter((id: string) => id !== item.id);
                  if (v) { this.checked.push(item.id); }
                })
                if (item.status === '已完成') {
                  this.Action('另存', () => this.exportFile(item.name, this.downloads.path(item), false))
                } else if (item.url) {
                  this.Action('重新下载', () => this.download(item.url))
                }
                this.Action('移除', () => this.removeTasks([item.id]))
              }
            }.width('100%')
          }.width('100%').padding(12).borderRadius(14).backgroundColor(CARD)
        }
      }, (item: Transfer) => item.id + item.status + item.received.toString())
    }.width('100%').layoutWeight(1)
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
      ForEach(this.current.media, (url: string) => {
        ListItem() {
          Row({ space: 7 }) {
            this.Item(url.split('?')[0].split('/').pop() || '视频', originOf(url), () => this.play(url))
            this.Action('播放', () => this.play(url))
            if (!this.current.incognito && !/\.m3u8([?#]|$)/i.test(url)) {
              this.Action('下载', () => this.download(url))
            }
          }.width('100%').padding({ right: 9 }).backgroundColor(CARD).borderRadius(14)
        }
      }, (url: string) => url)
    }.width('100%').layoutWeight(1)
  }

  private toggleDark(): void {
    this.settings.dark = !this.settings.dark;
    this.applyTheme();
    this.saveSettings();
  }

  private clearVisits(): void {
    this.confirm('清空普通浏览历史和最近关闭记录？', () => {
      this.visits = [];
      this.closed = [];
      this.put('visits', '[]');
      this.toast('历史记录已清空');
    });
  }

  private async importSettings(): Promise<void> {
    try {
      const raw = await readSelectedText();
      if (!raw) { return; }
      const options = this.parseSettings(raw);
      this.confirm('用文件中的设置替换当前偏好？', () => {
        this.lib.write('settings', JSON.stringify(options)).then(() => {
          this.settings = options;
          this.applyTheme();
          this.applyTracking();
          this.saveTabs();
          this.toast('已恢复设置');
        }).catch(() => this.toast('未能保存设置'));
      });
    } catch {
      this.toast('文件格式不正确，已保留当前设置');
    }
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
          Button(ENGINES[this.settings.engine] + '  ›').backgroundColor(FIELD).fontColor(INK).height(36).fontSize(15)
            .onClick(() => { this.settings.engine = (this.settings.engine + 1) % ENGINES.length; this.saveSettings(); })
        }.width('100%').backgroundColor(CARD).padding(12).borderRadius(14)
        Row({ space: 12 }) {
          Text('网页字号').fontColor(INK).layoutWeight(1)
          this.Action('−', () => { this.settings.zoom = Math.max(60, this.settings.zoom - 10); this.saveSettings(); })
          Text(this.settings.zoom + '%').fontColor(INK).fontSize(15)
          this.Action('＋', () => { this.settings.zoom = Math.min(200, this.settings.zoom + 10); this.saveSettings(); })
        }.width('100%').backgroundColor(CARD).padding(12).borderRadius(14)
        this.Switch('深色模式', this.settings.dark, (v: boolean) => { this.settings.dark = v; this.applyTheme(); })
        this.Switch('恢复普通标签', this.settings.restore, (v: boolean) => { this.settings.restore = v; this.saveTabs(); })
        this.Switch('记录浏览历史', this.settings.history, (v: boolean) => { this.settings.history = v; })
        this.Switch('横滑底栏切换标签', this.settings.gesture, (v: boolean) => { this.settings.gesture = v; })
        this.Switch('首页显示离线试读', this.settings.homeCard, (v: boolean) => { this.settings.homeCard = v; })
        this.Switch('加载网络图片', this.settings.images, (v: boolean) => { this.settings.images = v; })
        this.Switch('允许网页 JavaScript', this.settings.scripts, (v: boolean) => { this.settings.scripts = v; })
        this.Switch('智能跟踪防护', this.settings.tracking, (v: boolean) => {
          this.settings.tracking = v;
          this.applyTracking();
        })
        this.Switch('基础广告过滤', this.settings.block, (v: boolean) => { this.settings.block = v; })
        if (!this.current.incognito) {
          Row({ space: 8 }) {
            this.Action('备份设置', () => this.exportFile('jian-settings.json', JSON.stringify(this.settings)))
            this.Action('恢复设置', () => this.importSettings())
            this.Action('清除数据', () => this.open('清除数据'))
          }.width('100%').padding({ top: 6 })
        }
        Row() {
          this.Item('关于与使用指南', '简浏览器 0.2.0  ·  OpenHarmony', () => this.open('关于与使用指南'))
        }.width('100%').backgroundColor(CARD).borderRadius(14)
      }.width('100%').padding({ bottom: 18 })
    }.width('100%').layoutWeight(1)
  }

  @Builder
  private More() {
    Scroll() {
      Column({ space: 8 }) {
        if (this.panel === '清除数据') {
          Row() {
            this.Item('清空浏览历史', '同时清除最近关闭，不影响书签', () => this.clearVisits())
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
            this.Item('清除 Cookie 与网站数据', '可能退出已登录的网站', () => this.confirm('将清除普通标签的网站数据，是否继续？', () => {
              try {
                webview.WebCookieManager.clearAllCookiesSync(false);
                webview.WebStorage.deleteAllData(false);
                this.toast('已请求清除网站数据');
              } catch { this.toast('网站数据未完全清除'); }
            }))
          }.width('100%').backgroundColor(CARD).borderRadius(14)
        } else if (this.panel === '网页信息') {
          Text(this.current.title).fontSize(21).fontColor(INK).width('100%').fontWeight(FontWeight.Medium)
          Text(displayAddress(this.current.address)).fontSize(15).fontColor(MUTED).width('100%').copyOption(CopyOptions.LocalDevice)
          this.Hint(this.current.address.startsWith('https://') ? 'HTTPS 连接' :
            (isLocalPage(this.current.address) ? '内置离线页' : 'HTTP 明文连接'))
          this.Hint('本次运行已过滤 ' + this.blocked + ' 次匹配内置规则的请求。')
          this.Action('打开设置', () => this.open('设置'))
        } else {
          Image($r('app.media.app_icon')).width(62).height(62).borderRadius(16)
          Text('简浏览器  0.2.0').fontColor(INK).fontSize(21).fontWeight(FontWeight.Bold)
          Text('OpenHarmony  ·  ArkWeb').fontColor(MUTED).fontSize(14)
          this.Hint('点地址栏左侧切换搜索引擎。长按标签数字新建标签，横滑底栏切换。')
          this.Hint('长按菜单打开网页工具。可在当前页查找、阅读、保存离线副本或查找视频。')
          this.Hint('开始收集后，同一标签的同源页面会按站点保存。点击收集状态条停止。')
          this.Hint('无痕标签不会出现在恢复列表中。无痕模式无法隐藏网络连接。')
          this.Action('打开项目主页', () => this.newPage(this.current.incognito, 'https://github.com/yan450863-ui/jian-browser'))
        }
      }.width('100%').padding({ top: 10, bottom: 14 })
    }.width('100%').layoutWeight(1)
  }

  @Builder
  private Panel() {
    if (this.panel === '阅读' && this.article) {
      ForEach([this.article], (data: Article) => {
        Reader({ data: data, settings: $settings, initial: this.progress, offline: !!this.pageId,
          close: () => this.closeReader(), change: () => this.saveSettings(), progress: (v: number) => { this.progress = v; },
          stopped: () => this.remember(), save: () => this.capture(true), follow: (link: Link) => this.follow(link),
          original: () => this.confirm('打开原页面？', () => this.newPage(false, data.url)) })
      }, (data: Article) => this.pageId + data.url)
    } else {
      Column({ space: 9 }) {
        Row() {
          Text(this.panel).fontSize(22).fontWeight(FontWeight.Bold).fontColor(INK).layoutWeight(1)
          ToolButton({ icon: $r('app.media.nav_close'), label: '关闭', wide: this.wide, dark: this.settings.dark,
            action: () => this.onBackPress() })
        }.height(49).width('100%').padding({ left: 6 })
        if (this.panel === '标签页') {
          this.Tabs()
        } else if (this.panel === '书签' || this.panel === '历史' || this.panel === '最近关闭') {
          this.LibraryList()
        } else if (this.panel === '编辑书签') {
          this.BookEditor()
        } else if (this.panel === '离线资料') {
          this.Shelf()
        } else if (this.panel === '下载') {
          this.Transfers()
        } else if (this.panel === '视频资源') {
          this.MediaList()
        } else if (this.panel === '播放') {
          MediaPlayer({ source: this.video }).layoutWeight(1)
        } else if (this.panel === '翻译') {
          Translator({ source: this.translation }).layoutWeight(1)
        } else if (this.panel === '设置') {
          this.Settings()
        } else {
          this.More()
        }
      }.width('100%').height('100%').padding({ left: 13, right: 13, bottom: 10 }).backgroundColor(PAPER)
    }
  }

  build() {
    Stack({ alignContent: Alignment.Bottom }) {
      Column() {
        Stack() {
          ForEach(this.pages, (tab: Page) => {
            if (tab.active) {
              this.BrowserView(tab)
            }
          }, (tab: Page) => tab.id.toString())
          if (this.busy) {
            LoadingProgress().width(34).height(34)
          } else if (this.current.home) {
            this.StartPage()
          } else if (this.current.failed) {
            Column({ space: 14 }) {
              Text('暂时打不开这个网页').fontSize(22).fontColor(INK).fontWeight(FontWeight.Bold)
              Text('请检查网址和网络连接。').fontSize(15).fontColor(MUTED)
              Button('重试').fontSize(16).backgroundColor(ACCENT).onClick(() => this.visit(this.current.address))
            }.width('100%').height('100%').justifyContent(FlexAlign.Center).backgroundColor(PAPER)
          }
        }.width('100%').layoutWeight(1)
        if (this.collecting && !this.fullscreen) {
          Text((this.current.id === this.collecting && !this.current.home && originOf(this.current.address) === this.pack ?
            '正在收集' : '收集已暂停') + '  ·  ' + this.copies.filter((c: Copy) => c.folder === this.pack).length + ' 篇    点此停止')
            .width('100%').textAlign(TextAlign.Center).height(32).backgroundColor(CHOSEN).fontColor(INK)
            .fontSize(13).onClick(() => this.collect())
        }
        if (!this.fullscreen && !this.chromeHidden && !this.busy) {
          Row() {
            if (!this.current.home && this.current.progress < 100) {
              Row().height(2).width(this.current.progress + '%').backgroundColor(ACCENT)
            }
          }.height(2).backgroundColor($r('app.color.line')).width('100%')
          this.Toolbar()
        }
      }.width('100%').height('100%').backgroundColor(CARD)
      if (this.panel === '菜单' || this.panel === '网页工具') {
        this.Menu()
      } else if (this.panel) {
        this.Panel()
      }
    }.width('100%').height('100%')
    .onAreaChange((_old, area) => {
      this.wide = Number(area.width) >= 540;
      this.compact = Number(area.width) < 370;
    })
  }
}

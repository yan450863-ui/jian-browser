import { webview } from '@kit.ArkWeb';
import { preferences } from '@kit.ArkData';
import { GUIDE, LAKE, destination, displayAddress, isLocalPage, isWebUrl } from '../model/Address';

const INK: string = '#203B54';
const MUTED: string = '#597089';
const PAPER: string = '#F4F8FC';
const ACCENT: string = '#39658F';
const LIMIT: number = 6;

interface Favorite {
  title: string;
  url: string;
}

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

  constructor(id: number) {
    this.id = id;
  }

  hasPreviousPage(): boolean {
    // ArkWeb counts the empty document used to attach the controller as a history entry.
    const history = this.controller.getBackForwardEntries();
    if (history.currentIndex <= 0) {
      return false;
    }
    const previous = history.getItemAtIndex(history.currentIndex - 1).historyUrl;
    return !!previous && previous !== 'about:blank';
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
  action: () => void = () => {};

  build() {
    Button({ type: ButtonType.Normal }) {
      Image(this.icon).width(23).height(23)
    }.width(this.wide ? 48 : 38).height(44).borderRadius(12).backgroundColor(Color.Transparent)
    .enabled(this.available).opacity(this.available ? 1 : 0.38)
    .accessibilityText(this.label).onClick(() => this.action())
  }
}

@Entry
@Component
struct Index {
  @State private current: Page = new Page(1);
  @State private pages: Page[] = [];
  @State private showTabs: boolean = false;
  @State private editing: boolean = false;
  @State private draft: string = '';
  @State private favorites: Favorite[] = [];
  @State private wide: boolean = false;
  private nextId: number = 2;
  private store?: preferences.Preferences;
  private input: TextInputController = new TextInputController();

  aboutToAppear(): void {
    this.pages = [this.current];
    try {
      const ctx = this.getUIContext().getHostContext();
      if (!ctx) {
        return;
      }
      this.store = preferences.getPreferencesSync(ctx, { name: 'jian_bookmarks' });
      const raw = this.store.getSync('links', '[]') as string;
      const links = JSON.parse(raw) as Favorite[];
      this.favorites = links.filter((item: Favorite) =>
        typeof item.title === 'string' && typeof item.url === 'string' && isWebUrl(item.url));
    } catch {
      this.store = undefined;
      this.toast('书签暂时无法读取');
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
    return this.favorites.some((item: Favorite) => item.url === this.current.address);
  }

  private async toggleFavorite(): Promise<void> {
    const url = this.current.address;
    if (!isWebUrl(url) || this.current.failed) {
      return;
    }
    if (!this.store) {
      this.toast('书签暂时无法写入');
      return;
    }
    const saved = this.isSaved();
    const item: Favorite = { title: this.current.title.slice(0, 120) || url, url: url };
    const next = saved ? this.favorites.filter((f: Favorite) => f.url !== url) : [item, ...this.favorites];
    try {
      this.store.putSync('links', JSON.stringify(next));
      await this.store.flush();
      this.favorites = next;
      this.toast(saved ? '已移除书签' : '已存到首页书签');
    } catch {
      this.toast('书签保存失败');
    }
  }

  private submit(): void {
    const url = destination(this.draft);
    if (!url) {
      this.toast('请输入有效网址或搜索词');
      return;
    }
    this.visit(url);
  }

  private visit(url: string): void {
    if (!isWebUrl(url) && !isLocalPage(url)) {
      return;
    }
    const tab = this.current;
    if (!tab.ready) {
      this.toast('网页引擎正在启动，请稍后再试');
      return;
    }
    this.closeInput();
    tab.home = false;
    tab.failed = false;
    tab.address = url;
    tab.title = '';
    tab.progress = 4;
    try {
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

  private changePage(tab: Page): void {
    this.closeInput();
    this.current = tab;
    this.showTabs = false;
  }

  private newPage(): void {
    if (this.pages.length >= LIMIT) {
      this.toast('最多打开 6 个标签，请先关闭一个');
      return;
    }
    const next = new Page(this.nextId++);
    this.pages.push(next);
    this.changePage(next);
  }

  private removePage(tab: Page): void {
    const index = this.pages.indexOf(tab);
    if (index < 0) {
      return;
    }
    this.pages.splice(index, 1);
    if (this.pages.length === 0) {
      this.newPage();
    } else if (this.current.id === tab.id) {
      this.current = this.pages[Math.min(index, this.pages.length - 1)];
    }
  }

  private home(): void {
    this.closeInput();
    this.showTabs = false;
    this.current.home = true;
  }

  private navigate(back: boolean): void {
    const tab = this.current;
    this.closeInput();
    if (tab.home) {
      if (!back && tab.address) {
        tab.home = false;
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

  onBackPress(): boolean {
    if (this.editing) {
      this.closeInput();
    } else if (this.showTabs) {
      this.showTabs = false;
    } else if (!this.current.home) {
      this.navigate(true);
    } else if (this.pages.length > 1) {
      this.removePage(this.current);
    } else {
      return false;
    }
    return true;
  }

  @Builder
  private BrowserView(tab: Page) {
    Web({ src: 'about:blank', controller: tab.controller })
      .width('100%').height('100%')
      .visibility(this.current.id === tab.id && !this.current.home && !this.current.failed &&
        !this.showTabs ? Visibility.Visible : Visibility.Hidden)
      .javaScriptAccess(true)
      .domStorageAccess(true)
      .fileAccess(false)
      .mixedMode(MixedMode.None)
      .zoomAccess(true)
      .onControllerAttached(() => { tab.ready = true; })
      .onLoadIntercept((event) => {
        if (!event || !event.data.isMainFrame()) {
          return false;
        }
        const url = event.data.getRequestUrl();
        return url !== 'about:blank' && !isLocalPage(url) && !isWebUrl(url);
      })
      .onPageBegin((event) => {
        if (!event || event.url === 'about:blank') {
          return;
        }
        tab.failed = false;
        tab.address = event.url;
        tab.title = '';
        tab.progress = 5;
      })
      .onProgressChange((event) => {
        if (event && !tab.failed) {
          tab.progress = event.newProgress;
        }
      })
      .onTitleReceive((event) => {
        if (event && event.title !== 'about:blank') {
          tab.title = event.title;
        }
      })
      .onPageEnd((event) => {
        if (event && event.url !== 'about:blank') {
          if (!tab.failed) {
            tab.address = event.url;
          }
          tab.progress = 100;
          tab.updateHistory();
          console.info('JianBrowser: page ended, local=' + isLocalPage(event.url) + ', failed=' + tab.failed);
        }
      })
      .onErrorReceive((event) => {
        if (event && event.request.isMainFrame() && event.error.getErrorCode() !== -3) {
          tab.progress = 100;
          tab.failed = true;
          tab.updateHistory();
          console.warn('JianBrowser: page failed ' + event.error.getErrorCode());
        }
      })
  }

  @Builder
  private Shortcut(letter: string, label: string, tint: string, link: string) {
    Column({ space: 7 }) {
      Text(letter).fontSize(20).fontWeight(FontWeight.Bold).fontColor(tint)
        .width(46).height(46).borderRadius(15).backgroundColor(Color.White)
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
          Text('简浏览器').fontSize(28).fontWeight(FontWeight.Bold).fontColor(INK)
        }.margin({ top: this.wide ? 22 : 65, bottom: 22 })

        Row() {
          this.Shortcut('必', '必应', '#058581', 'https://cn.bing.com/')
          this.Shortcut('百', '百度', '#384ED2', 'https://www.baidu.com/')
          this.Shortcut('G', 'GitHub', '#232D3D', 'https://github.com/yan450863-ui/jian-browser')
          this.Shortcut('鸿', '开源鸿蒙', '#39658F', 'https://www.openharmony.cn/')
        }.justifyContent(FlexAlign.SpaceBetween).width('100%')

        Row({ space: 16 }) {
          Image($r('app.media.coast_card')).width('38%').height(94).objectFit(ImageFit.Cover)
          Column({ space: 6 }) {
            Text('离线试读  ·  沿途').fontSize(12).fontColor(MUTED)
            Text('去看灯塔').fontSize(20).fontWeight(FontWeight.Medium).fontColor(INK)
          }.alignItems(HorizontalAlign.Start).layoutWeight(1)
          Image($r('app.media.nav_forward')).width(21).height(21).margin({ right: 16 })
        }.margin({ top: 22 }).width('100%').backgroundColor(Color.White).borderRadius(18)
        .clip(true).onClick(() => this.visit(GUIDE))

        if (this.favorites.length > 0) {
          Text('书签').fontColor(INK).fontSize(16).fontWeight(FontWeight.Medium)
            .width('100%').margin({ top: 20, bottom: 8 })
          ForEach(this.favorites, (item: Favorite) => {
            Row({ space: 10 }) {
              Image($r('app.media.nav_bookmark_saved')).width(20).height(20)
              Column({ space: 3 }) {
                Text(item.title).fontSize(15).fontColor(INK).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
                Text(item.url).fontSize(12).fontColor(MUTED).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
              }.alignItems(HorizontalAlign.Start).layoutWeight(1)
            }.width('100%').padding(12).borderRadius(12).margin({ bottom: 6 })
            .backgroundColor(Color.White).onClick(() => this.visit(item.url))
          }, (item: Favorite) => item.url)
        }
      }.width('90%').constraintSize({ maxWidth: 540 }).padding({ bottom: 24 })
    }.width('100%').height('100%').align(Alignment.Top).backgroundColor(PAPER)
  }

  @Builder
  private Toolbar() {
    Row({ space: 2 }) {
      if (!this.editing) {
        ToolButton({ icon: $r('app.media.nav_back'), label: '返回', wide: this.wide,
          available: !this.current.home, action: () => this.navigate(true) })
        if (this.wide || this.current.canGoForward()) {
          ToolButton({ icon: $r('app.media.nav_forward'), label: '前进', wide: this.wide,
            available: this.current.canGoForward(), action: () => this.navigate(false) })
        }
        ToolButton({ icon: $r('app.media.nav_home'), label: '首页', wide: this.wide,
          available: !this.current.home, action: () => this.home() })
      }

      Row() {
        if (this.current.home && !this.editing) {
          Image($r('app.media.nav_search')).width(21).height(21).margin({ left: 10 })
        }
        TextInput({ text: this.editing ? this.draft :
          (this.current.home ? '' : displayAddress(this.current.address)),
          placeholder: '搜索或输入网址', controller: this.input })
          .layoutWeight(1).height(40).fontSize(15).fontColor(INK)
          .backgroundColor(Color.Transparent).padding({ left: 8, right: 4 })
          .enterKeyType(EnterKeyType.Go).maxLength(4096).selectAll(true)
          .onFocus(() => {
            this.draft = this.current.home || isLocalPage(this.current.address) ? '' : this.current.address;
            this.editing = true;
          })
          .onChange((text: string) => { this.draft = text; })
          .onSubmit(() => this.submit())
          .onBlur(() => { this.editing = false; })
        if (!this.current.home && !this.editing) {
          ToolButton({ icon: this.current.progress < 100 ? $r('app.media.nav_stop') : $r('app.media.nav_reload'),
            label: this.current.progress < 100 ? '停止' : '刷新', wide: this.wide, action: () => this.reloadOrStop() })
        }
      }.layoutWeight(1).height(42).borderRadius(21).backgroundColor('#EDF2F7')

      if (this.editing) {
        Button('前往').height(40).width(64).fontSize(15).backgroundColor(ACCENT)
          .onClick(() => this.submit())
        ToolButton({ icon: $r('app.media.nav_close'), label: '取消', wide: this.wide, action: () => this.closeInput() })
      } else {
        if (!this.current.home && isWebUrl(this.current.address) && !this.current.failed) {
          ToolButton({ icon: this.isSaved() ? $r('app.media.nav_bookmark_saved') : $r('app.media.nav_bookmark'),
            label: this.isSaved() ? '移除书签' : '添加书签', wide: this.wide, action: () => { this.toggleFavorite(); } })
        }
        Button({ type: ButtonType.Normal }) {
          Text(this.pages.length.toString()).fontSize(14).fontColor(INK).fontWeight(FontWeight.Medium)
            .width(23).height(23).textAlign(TextAlign.Center).borderRadius(6).border({ color: INK, width: 1.6 })
        }.width(42).height(44).backgroundColor(Color.Transparent).accessibilityText('管理标签页')
        .onClick(() => { this.showTabs = true; })
      }
    }.width('100%').padding({ left: 7, right: 7 }).height(58).backgroundColor(Color.White)
  }

  @Builder
  private TabList() {
    Column() {
      Row() {
        Text('标签页').fontSize(23).fontColor(INK).fontWeight(FontWeight.Bold).layoutWeight(1)
        ToolButton({ icon: $r('app.media.nav_add'), label: '新建标签', wide: this.wide, action: () => this.newPage() })
        ToolButton({ icon: $r('app.media.nav_close'), label: '关闭标签面板', wide: this.wide,
          action: () => { this.showTabs = false; } })
      }.width('100%').height(62)
      List({ space: 10 }) {
        ForEach(this.pages, (item: Page) => {
          ListItem() {
            Row({ space: 10 }) {
              Column({ space: 4 }) {
                Text(item.home ? '首页' : (item.title || displayAddress(item.address)))
                  .fontSize(17).fontColor(INK).fontWeight(FontWeight.Medium)
                  .maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
                Text(item.home ? '简浏览器' : displayAddress(item.address)).fontSize(13).fontColor(MUTED)
                  .maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
              }.alignItems(HorizontalAlign.Start).layoutWeight(1).padding(12)
              .onClick(() => this.changePage(item))
              ToolButton({ icon: $r('app.media.nav_close'), label: '关闭此标签', wide: this.wide,
                action: () => this.removePage(item) })
            }.padding({ right: 6 }).width('100%').borderRadius(16)
            .backgroundColor(item.id === this.current.id ? '#DCEAF8' : Color.White)
          }
        }, (item: Page) => item.id.toString())
      }.width('100%').layoutWeight(1)
    }.width('100%').height('100%').padding({ left: 20, right: 20, bottom: 12 }).backgroundColor(PAPER)
  }

  build() {
    Column() {
      Stack() {
        ForEach(this.pages, (tab: Page) => {
          this.BrowserView(tab)
        }, (tab: Page) => tab.id.toString())
        if (this.showTabs) {
          this.TabList()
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
      if (!this.showTabs) {
        Row() {
          if (!this.current.home && this.current.progress < 100) {
            Row().height(2).width(this.current.progress + '%').backgroundColor(ACCENT)
          }
        }.height(2).backgroundColor('#E5EDF4').width('100%')
        this.Toolbar()
      }
    }.width('100%').height('100%').backgroundColor(Color.White)
    .onAreaChange((_old, area) => { this.wide = Number(area.width) >= 540; })
  }
}

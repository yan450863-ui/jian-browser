import { webview } from '@kit.ArkWeb';
import { Article, Link, Options } from '../model/Library';
import { GUIDE, LAKE, isLocalPage } from '../model/Address';
import { segments, translatorOrigin, resultScript } from '../model/Translation';
import { decodeResult } from '../model/Archive';

const INK: Resource = $r('app.color.ink');
const MUTED: Resource = $r('app.color.muted');
const FIELD: Resource = $r('app.color.field');
const CARD: Resource = $r('app.color.card');
const ACCENT: Resource = $r('app.color.accent');
const PAPERS: string[] = ['#FFFEF9', '#F6EBD5', '#16222E'];
const LANGUAGES: string[] = ['中文', '英语', '日语', '韩语', '法语', '德语'];
const CODES: string[] = ['zh-CN', 'en', 'ja', 'ko', 'fr', 'de'];

@Component
export struct Reader {
  @Prop data: Article;
  @Link settings: Options;
  @Prop initial: number;
  @Prop offline: boolean;
  @Prop previous: string = '';
  @Prop next: string = '';
  @Prop previousUrl: string = '';
  @Prop nextUrl: string = '';
  @State private percent: number = 0;
  @State private viewport: number = 0;
  @State private contentHeight: number = 0;
  jump: (offset: number) => void = () => {};
  close: () => void = () => {};
  change: () => void = () => {};
  save: () => void = () => {};
  original: () => void = () => {};
  follow: (link: Link) => void = () => {};
  progress: (offset: number) => void = () => {};
  stopped: () => void = () => {};
  private scroller: Scroller = new Scroller();
  private restored: boolean = false;

  private articleText(): string {
    if (!isLocalPage(this.data.url)) { return this.data.text; }
    return this.data.text.split('\n').filter((s: string) => {
      const line = s.trim();
      return !/^(去看灯塔|林间泛舟|下一篇\s+林间泛舟\s*→|←\s*上一篇\s+去看灯塔)$/.test(line);
    }).join('\n').replace(/\n{3,}/g, '\n\n').trim();
  }

  private related(): Link[] {
    return this.data.links.filter((item: Link) => item.url !== this.previousUrl && item.url !== this.nextUrl);
  }

  private color(): string {
    return this.settings.paper === 2 ? '#E0E9F3' : '#263C47';
  }

  private move(): void {
    if (!this.restored && this.viewport > 0 && this.contentHeight > 0) {
      this.restored = true;
      if (this.initial > 0) {
        this.scroller.scrollTo({ xOffset: 0, yOffset: this.initial });
      }
      this.percent = this.ratio(this.initial);
    }
  }

  private ratio(offset: number): number {
    const limit = this.contentHeight - this.viewport;
    return limit <= 0 ? 100 : Math.min(100, Math.max(0, Math.round(offset / limit * 100)));
  }

  @Builder
  private Action(label: string, act: () => void) {
    Button(label).fontSize(14).height(34).backgroundColor(FIELD).fontColor(INK)
      .onClick(act)
  }

  build() {
    Column() {
      Row() {
        Button(this.offline ? '目录' : '返回').height(34).fontSize(14).fontColor(INK).backgroundColor(FIELD).onClick(this.close)
        Text(this.offline ? '离线  ·  ' + this.percent + '%' : '阅读模式').fontColor(this.color()).fontWeight(FontWeight.Medium)
          .fontSize(16).textAlign(TextAlign.Center).layoutWeight(1)
        Button(this.offline ? '打开原页' : '保存离线').height(34).fontSize(14).backgroundColor(ACCENT)
          .onClick(() => { if (this.offline) { this.original(); } else { this.save(); } })
      }.height(50).padding({ left: 12, right: 12 }).width('100%')
      Scroll(this.scroller) {
        Column({ space: 18 }) {
          Text(this.data.title).fontSize(this.settings.font + 9).fontWeight(FontWeight.Bold)
            .width('100%').fontColor(this.color())
          if (!this.data.pictures.length && (this.data.url === GUIDE || this.data.url === LAKE)) {
            Image(this.data.url === GUIDE ? $rawfile('coast.jpg') : $rawfile('lake.jpg'))
              .width('100%').height(176).objectFit(ImageFit.Cover).borderRadius(12)
          }
          ForEach(this.data.pictures, (src: string) => {
            Image(src).width('100%').objectFit(ImageFit.Contain).autoResize(true).borderRadius(10)
          }, (src: string, i: number) => i.toString())
          Text(this.articleText()).fontSize(this.settings.font).lineHeight(this.settings.font * 1.84)
            .fontFamily(this.settings.serif ? 'serif' : 'sans-serif').width('100%')
            .fontColor(this.color()).copyOption(CopyOptions.LocalDevice)
          if (this.related().length > 0) {
            Divider().color('#608198AA')
            Text('相关页面').width('100%').fontColor(this.color()).fontWeight(FontWeight.Bold)
            ForEach(this.related(), (link: Link) => {
              Text(link.title).width('100%').fontColor(this.settings.paper === 2 ? '#A3D6FF' : '#255E8F')
                .fontSize(16).onClick(() => this.follow(link))
            }, (link: Link) => link.url)
          }
          if (this.previous || this.next) {
            Divider().color('#608198AA')
            if (this.previous) {
              Text('上一篇　' + this.previous).fontColor(this.color()).fontSize(16).width('100%')
                .maxLines(2).onClick(() => this.jump(-1))
            }
            if (this.next) {
              Text('下一篇　' + this.next).fontColor(this.color()).fontSize(16).width('100%')
                .maxLines(2).onClick(() => this.jump(1))
            }
          }
        }.width('88%').constraintSize({ maxWidth: 720 }).padding({ top: 22, bottom: 54 })
        .onAreaChange((_old, area) => { this.contentHeight = Number(area.height); this.move(); })
      }.layoutWeight(1).width('100%').align(Alignment.Top).onDidScroll(() => {
        if (this.restored) {
          const offset = this.scroller.currentOffset().yOffset;
          this.percent = this.ratio(offset);
          this.progress(offset);
        }
      }).onScrollStop(() => this.stopped()).onAreaChange((_old, area) => {
        this.viewport = Number(area.height);
        this.move();
      })
      Row({ space: 7 }) {
        this.Action('A−', () => { this.settings.font = Math.max(14, this.settings.font - 2); this.change(); })
        Text(this.settings.font.toString()).fontColor(this.color()).fontSize(15)
        this.Action('A+', () => { this.settings.font = Math.min(32, this.settings.font + 2); this.change(); })
        this.Action(this.settings.serif ? '宋体' : '黑体', () => { this.settings.serif = !this.settings.serif; this.change(); })
        this.Action(['白纸', '暖黄', '夜间'][this.settings.paper], () => {
          this.settings.paper = (this.settings.paper + 1) % 3;
          this.change();
        })
      }.height(50).justifyContent(FlexAlign.Center).width('100%')
    }.width('100%').height('100%').backgroundColor(PAPERS[this.settings.paper])
  }
}

@Component
export struct Translator {
  @Prop source: string;
  @Prop canRead: boolean = false;
  readText: () => Promise<string> = async () => '';
  copyText: (value: string) => void = () => {};
  @State private provider: number = 0;
  @State private language: number = 0;
  @State private selection: string = '';
  @State private url: string = '';
  @State private failed: boolean = false;
  @State private output: string = '';
  @State private pieces: string[] = [];
  @State private piece: number = 0;
  @State private loading: boolean = false;
  @State private notice: string = '';
  private timer: number = -1;
  private serial: number = 0;
  private controller: webview.WebviewController = new webview.WebviewController();

  aboutToDisappear(): void {
    this.cancelPoll();
  }

  private cancelPoll(): void {
    this.serial++;
    if (this.timer !== -1) { clearTimeout(this.timer); this.timer = -1; }
  }

  private reset(): void {
    this.cancelPoll();
    this.url = '';
    this.selection = '';
    this.output = '';
    this.notice = '';
    this.failed = false;
  }

  private async checkResult(serial: number, attempt: number): Promise<void> {
    if (serial !== this.serial || !this.url || this.failed) { return; }
    try {
      if (translatorOrigin(this.provider, this.controller.getUrl())) {
        const text = decodeResult(await this.controller.runJavaScript(resultScript(this.provider))).trim();
        if (serial !== this.serial) { return; }
        if (text && !['...', '…', '正在翻译…', 'Translating...', 'null', 'undefined'].includes(text)) {
          this.output = text.slice(0, 6000);
          return;
        }
      }
    } catch {}
    if (serial !== this.serial) { return; }
    if (attempt < 19) {
      this.timer = setTimeout(() => this.checkResult(serial, attempt + 1), 600);
    } else {
      this.notice = '未能读取译文，可在下方网页中选择文字复制。';
    }
  }

  private selectPiece(index: number): void {
    if (index < 0 || index >= this.pieces.length) { return; }
    this.reset();
    this.piece = index;
    this.source = this.pieces[index];
  }

  private async readPage(): Promise<void> {
    if (this.loading) { return; }
    this.loading = true;
    const serial = this.serial;
    try {
      const values = segments(await this.readText());
      if (serial !== this.serial) { return; }
      if (!values.length) { throw new Error('empty'); }
      this.pieces = values;
      this.selectPiece(0);
    } catch {
      this.notice = '当前网页无法提取正文，可手动输入。';
    } finally { this.loading = false; }
  }

  private go(): void {
    if (!this.source.trim()) {
      return;
    }
    const code = CODES[this.language];
    const base = this.provider === 0 ? 'https://www.bing.com/translator?from=auto&to=' +
      (this.language ? code : 'zh-Hans') + '&text=' :
      'https://translate.google.com/?sl=auto&tl=' + code + '&op=translate&text=';
    this.reset();
    try {
      this.url = base + encodeURIComponent(this.source.trim().slice(0, 1500));
      const serial = this.serial;
      this.timer = setTimeout(() => this.checkResult(serial, 0), 750);
    } catch { this.notice = '文本格式有误，请检查后重试'; }
  }

  @Builder
  private LinkButton(label: string, action: () => void, available: boolean = true) {
    Button(label).fontSize(14).height(34).padding({ left: 12, right: 12 }).fontColor(INK)
      .backgroundColor(FIELD).enabled(available).onClick(action)
  }

  @Builder
  private Segments() {
    Row({ space: 7 }) {
      this.LinkButton('上一段', () => this.selectPiece(this.piece - 1), this.piece > 0)
      Text((this.piece + 1) + ' / ' + this.pieces.length).fontColor(MUTED).fontSize(14)
      this.LinkButton('下一段', () => this.selectPiece(this.piece + 1), this.piece + 1 < this.pieces.length)
      Blank()
      this.LinkButton('退出分段', () => {
        this.reset();
        this.pieces = [];
        this.source = '';
      })
    }.width('100%')
  }

  build() {
    Column({ space: 8 }) {
      if (this.pieces.length) { this.Segments() }
      if (!this.url || this.failed) {
        Scroll() {
          Column({ space: 9 }) {
            Row({ space: 6 }) {
              ForEach(['Bing', 'Google'], (provider: string, index: number) => {
                Button(provider).height(34).fontSize(14).backgroundColor(this.provider === index ? ACCENT : FIELD)
                  .fontColor(this.provider === index ? Color.White : INK).onClick(() => { this.provider = index; })
              })
              Blank()
              this.LinkButton(LANGUAGES[this.language] + '  ›', () => { this.language = (this.language + 1) % LANGUAGES.length; })
            }.width('100%')
            TextArea({ text: this.source, placeholder: '选中网页文字后点翻译，或直接输入' })
              .backgroundColor(FIELD).fontColor(INK).fontSize(16).maxLength(1500).height(88)
              .onChange((value: string) => {
                this.source = value;
                if (this.pieces.length) { this.pieces[this.piece] = value; }
              })
            Text(this.failed ? '服务暂时无法打开，可重试或切换服务商。' : this.notice ||
              '点翻译后，仅将当前框内的文字发送给所选服务商。请勿输入敏感信息。')
              .fontSize(13).fontColor(MUTED).width('100%')
            Row({ space: 8 }) {
              if (this.canRead && !this.pieces.length) {
                this.LinkButton(this.loading ? '提取中…' : '提取正文', () => this.readPage(), !this.loading)
              }
              Button('翻译成' + LANGUAGES[this.language]).backgroundColor(ACCENT).layoutWeight(1).height(38)
                .enabled(!!this.source.trim() && !this.loading).onClick(() => this.go())
            }.width('100%')
          }.width('100%')
        }.width('100%').layoutWeight(1).align(Alignment.Top)
      } else {
        if (this.output) {
          Scroll() {
            Column({ space: 10 }) {
              Text(this.source).fontSize(14).lineHeight(21).fontColor(MUTED).width('100%')
              Divider()
              Text(this.output).fontSize(18).lineHeight(29).fontColor(INK).width('100%').copyOption(CopyOptions.LocalDevice)
            }.width('100%')
          }.width('100%').layoutWeight(1).align(Alignment.Top)
        } else {
          if (this.notice) { Text(this.notice).fontSize(13).fontColor(MUTED) }
          Web({ src: this.url, controller: this.controller, incognitoMode: true })
            .domStorageAccess(false).fileAccess(false).enableAutoFill(false).mixedMode(MixedMode.None)
            .geolocationAccess(false).onPermissionRequest((event) => { if (event) { event.request.deny(); } })
            .onTextSelectionChange((value: string) => { this.selection = value.slice(0, 6000); })
            .onLoadIntercept((e) => {
              if (!e || !e.data.isMainFrame()) { return false; }
              return !translatorOrigin(this.provider, e.data.getRequestUrl());
            })
            .onErrorReceive((e) => {
              if (e && e.request.isMainFrame() && e.error.getErrorCode() !== -3) { this.failed = true; this.cancelPoll(); }
            })
            .width('100%').layoutWeight(1)
        }
        Row({ space: 6 }) {
          this.LinkButton('修改或切换服务', () => this.reset())
          Button(this.output ? '复制译文' : (this.selection ? '复制所选' : '请选中译文')).fontSize(14)
            .backgroundColor(ACCENT).enabled(!!this.output || !!this.selection).height(35)
            .onClick(() => this.copyText(this.output || this.selection))
        }
      }
    }.height('100%').width('100%').padding(12).backgroundColor(CARD)
  }
}

@Component
export struct MediaPlayer {
  @Prop source: string;
  resumeAt: number = 0;
  recordId: string = '';
  record: (key: string, seconds: number, duration: number) => void = () => {};
  private lastSaved: number = 0;
  private started: boolean = false;
  private completed: boolean = false;
  private receivedPosition: boolean = false;
  @State private rate: number = 2;
  @State private duration: number = 0;
  @State private playedTime: number = 0;
  @State private playing: boolean = false;
  @State private failed: boolean = false;
  @State private looping: boolean = false;
  @State private muted: boolean = false;
  @State private scaleFactor: number = 1;
  @State private hint: string = '';
  private originalScale: number = 1;
  private rewindTimer: number = -1;
  private playerWidth: number = 360;
  private ctrl: VideoController = new VideoController();
  private rates: PlaybackSpeed[] = [PlaybackSpeed.SPEED_FORWARD_0_50_X, PlaybackSpeed.Speed_Forward_0_75_X,
    PlaybackSpeed.Speed_Forward_1_00_X, PlaybackSpeed.Speed_Forward_1_25_X, PlaybackSpeed.SPEED_FORWARD_1_50_X,
    PlaybackSpeed.Speed_Forward_2_00_X, PlaybackSpeed.SPEED_FORWARD_3_00_X];
  private start: number = 0;
  private before: number = 2;

  private startHold(left: boolean): void {
    this.before = this.rate;
    if (left) {
      this.hint = '快退';
      this.seek(this.playedTime - 5);
      this.rewindTimer = setInterval(() => { this.seek(this.playedTime - 5); }, 500);
    } else {
      this.rate = this.rate >= 5 ? 6 : 5;
      this.hint = this.rate === 6 ? '3× 快进' : '2× 快进';
    }
  }

  private endHold(): void {
    if (this.rewindTimer !== -1) {
      clearInterval(this.rewindTimer);
      this.rewindTimer = -1;
    }
    if (this.hint) { this.rate = this.before; }
    this.hint = '';
  }

  private checkpoint(force: boolean): void {
    if (!this.recordId || !this.started || !this.receivedPosition || this.completed || this.failed) { return; }
    if (!force && Date.now() - this.lastSaved < 10000) { return; }
    this.lastSaved = Date.now();
    this.record(this.recordId, this.playedTime, this.duration);
  }

  aboutToDisappear(): void {
    this.checkpoint(true);
    this.endHold();
  }

  private toggle(): void {
    if (this.playing) {
      this.ctrl.pause();
    } else {
      this.ctrl.start();
    }
  }

  private seek(time: number): void {
    if (this.duration > 0) {
      this.ctrl.setCurrentTime(Math.max(0, Math.min(this.duration, time)));
    }
  }

  build() {
    Column() {
      if (this.failed) {
        Text(this.source.startsWith('file:') ? '无法播放，请检查文件或另存后使用其他播放器' : '无法播放此资源，请返回原网页观看').fontColor(Color.White).layoutWeight(1)
      } else {
        Stack() {
          Video({ src: this.source, currentProgressRate: this.rates[this.rate], controller: this.ctrl })
          .width('100%').height('100%').autoPlay(true).controls(true).muted(this.muted).loop(this.looping)
          .scale({ x: this.scaleFactor, y: this.scaleFactor })
          .onPrepared((e) => {
            this.duration = e.duration;
            if (this.resumeAt >= 30 && e.duration - this.resumeAt > 12) {
              this.seek(this.resumeAt);
              this.playedTime = this.resumeAt;
            }
          })
          .onUpdate((e) => {
            if (e.time > 0 && this.started) {
              this.receivedPosition = true;
              this.playedTime = e.time;
              this.checkpoint(false);
            }
          })
          .onStart(() => { this.playing = true; this.started = true; this.completed = false; })
          .onPause(() => { this.playing = false; this.checkpoint(true); })
          .onFinish(() => {
            this.playing = false;
            this.completed = true;
            this.record(this.recordId, 0, this.duration);
          })
          .onError(() => { this.failed = true; })
          .parallelGesture(GestureGroup(GestureMode.Exclusive,
            TapGesture({ count: 2 }).onAction(() => this.toggle()),
            PanGesture({ direction: PanDirection.Horizontal, distance: 15 })
              .onActionStart(() => { this.start = this.playedTime; })
              .onActionEnd((e) => { this.seek(this.start + e.offsetX / 5); }),
            PinchGesture().onActionStart(() => { this.originalScale = this.scaleFactor; })
              .onActionUpdate((event) => {
                this.scaleFactor = Math.max(1, Math.min(3, this.originalScale * event.scale));
              }),
            LongPressGesture({ duration: 450 }).onAction((event) => {
              this.startHold(event.fingerList[0].localX < this.playerWidth / 2);
            }).onActionEnd(() => this.endHold()).onActionCancel(() => this.endHold())
          ))
          if (this.hint) {
            Text(this.hint).fontSize(16).fontColor(Color.White).backgroundColor('#B0000000').padding(10).borderRadius(14)
          }
        }.width('100%').layoutWeight(1).clip(true).onAreaChange((_previous, area) => { this.playerWidth = Number(area.width); })
      }
      Scroll() {
        Row({ space: 8 }) {
          if (this.scaleFactor > 1) {
            Text('复原画面').fontColor(Color.White).padding(9).fontSize(14).onClick(() => { this.scaleFactor = 1; })
          }
          ForEach(['0.5', '0.75', '1', '1.25', '1.5', '2', '3'], (speed: string, i: number) => {
            Text(speed + '×').fontSize(14).fontColor(this.rate === i ? '#91D3FF' : '#FFFFFF')
              .padding(9).onClick(() => { this.rate = i; })
          })
          Text(this.muted ? '恢复声音' : '静音').fontColor(Color.White).padding(9).fontSize(14)
            .onClick(() => { this.muted = !this.muted; })
          Text(this.looping ? '取消循环' : '循环').fontColor(Color.White).padding(9).fontSize(14)
            .onClick(() => { this.looping = !this.looping; })
        }
      }.scrollable(ScrollDirection.Horizontal).width('100%').height(44)
    }.width('100%').height('100%').backgroundColor('#101923')
  }
}

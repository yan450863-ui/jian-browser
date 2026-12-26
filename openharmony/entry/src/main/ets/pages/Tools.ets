import { webview } from '@kit.ArkWeb';
import { Article, Link, Options } from '../model/Library';
import { originOf } from '../model/Address';

const INK: Resource = $r('app.color.ink');
const MUTED: Resource = $r('app.color.muted');
const FIELD: Resource = $r('app.color.field');
const CARD: Resource = $r('app.color.card');
const ACCENT: Resource = $r('app.color.accent');
const PAPERS: string[] = ['#FFFEF9', '#F6EBD5', '#16222E'];

@Component
export struct Reader {
  @Prop data: Article;
  @Link settings: Options;
  @Prop initial: number;
  @Prop offline: boolean;
  close: () => void = () => {};
  change: () => void = () => {};
  save: () => void = () => {};
  original: () => void = () => {};
  follow: (link: Link) => void = () => {};
  progress: (offset: number) => void = () => {};
  stopped: () => void = () => {};
  private scroller: Scroller = new Scroller();
  private restored: boolean = false;

  private color(): string {
    return this.settings.paper === 2 ? '#E0E9F3' : '#263C47';
  }

  private move(): void {
    if (!this.restored) {
      this.restored = true;
      if (this.initial > 0) {
        this.scroller.scrollTo({ xOffset: 0, yOffset: this.initial });
      }
    }
  }

  @Builder
  private Action(label: string, act: () => void) {
    Button(label).fontSize(14).height(34).backgroundColor(FIELD).fontColor(INK)
      .onClick(act)
  }

  build() {
    Column() {
      Row() {
        Button('返回').height(34).fontSize(14).fontColor(INK).backgroundColor(FIELD).onClick(this.close)
        Text(this.offline ? '离线阅读' : '阅读模式').fontColor(this.color()).fontWeight(FontWeight.Medium)
          .fontSize(16).textAlign(TextAlign.Center).layoutWeight(1)
        Button(this.offline ? '打开原页' : '保存离线').height(34).fontSize(14).backgroundColor(ACCENT)
          .onClick(() => { if (this.offline) { this.original(); } else { this.save(); } })
      }.height(50).padding({ left: 12, right: 12 }).width('100%')
      Scroll(this.scroller) {
        Column({ space: 18 }) {
          Text(this.data.title).fontSize(this.settings.font + 9).fontWeight(FontWeight.Bold)
            .width('100%').fontColor(this.color())
          ForEach(this.data.pictures, (src: string) => {
            Image(src).width('100%').objectFit(ImageFit.Contain).autoResize(true).borderRadius(10)
          }, (src: string, i: number) => i.toString())
          Text(this.data.text).fontSize(this.settings.font).lineHeight(this.settings.font * 1.84)
            .fontFamily(this.settings.serif ? 'serif' : 'sans-serif').width('100%')
            .fontColor(this.color()).copyOption(CopyOptions.LocalDevice)
          if (this.data.links.length > 0) {
            Divider().color('#608198AA')
            Text('相关页面').width('100%').fontColor(this.color()).fontWeight(FontWeight.Bold)
            ForEach(this.data.links, (link: Link) => {
              Text(link.title).width('100%').fontColor(this.settings.paper === 2 ? '#A3D6FF' : '#255E8F')
                .fontSize(16).onClick(() => this.follow(link))
            }, (link: Link) => link.url)
          }
        }.width('88%').constraintSize({ maxWidth: 720 }).padding({ top: 22, bottom: 54 })
      }.layoutWeight(1).width('100%').align(Alignment.Top).onDidScroll(() => {
        if (this.restored) {
          this.progress(this.scroller.currentOffset().yOffset);
        }
      }).onScrollStop(() => this.stopped()).onAreaChange(() => this.move())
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
  @State private provider: number = 0;
  @State private url: string = '';
  @State private failed: boolean = false;
  private controller: webview.WebviewController = new webview.WebviewController();

  private go(): void {
    if (!this.source.trim()) {
      return;
    }
    const base = this.provider === 0 ? 'https://www.bing.com/translator?from=auto&to=zh-Hans&text=' :
      'https://translate.google.com/?sl=auto&tl=zh-CN&op=translate&text=';
    this.failed = false;
    this.url = base + encodeURIComponent(this.source.trim().slice(0, 1500));
  }

  build() {
    Column({ space: 10 }) {
      if (!this.url || this.failed) {
        Row({ space: 8 }) {
          ForEach(['Bing', 'Google'], (provider: string, i: number) => {
            Button(provider).height(36).fontSize(15).backgroundColor(this.provider === i ? ACCENT : FIELD)
              .fontColor(this.provider === i ? Color.White : INK).onClick(() => { this.provider = i; })
          })
        }.width('100%')
        TextArea({ text: this.source, placeholder: '选中网页文字后点翻译，或在这里输入' })
          .backgroundColor(FIELD).fontColor(INK).fontSize(16).maxLength(1500).height(100)
          .onChange((text: string) => { this.source = text; })
        Text(this.failed ? '服务暂时无法打开，可重试或切换服务商。' :
          '点击翻译会把上方文字发送给所选服务商。请勿输入敏感信息。')
          .fontSize(13).fontColor(MUTED).width('100%')
        Button('翻译成中文').backgroundColor(ACCENT).width('100%').enabled(!!this.source.trim())
          .onClick(() => this.go())
      } else {
        Web({ src: this.url, controller: this.controller, incognitoMode: true })
          .domStorageAccess(false).fileAccess(false).enableAutoFill(false).mixedMode(MixedMode.None)
          .onLoadIntercept((e) => {
            if (!e || !e.data.isMainFrame()) {
              return false;
            }
            const origin = originOf(e.data.getRequestUrl());
            return this.provider === 0 ? !['https://www.bing.com', 'https://cn.bing.com'].includes(origin) :
              origin !== 'https://translate.google.com';
          })
          .onErrorReceive((e) => { if (e && e.request.isMainFrame() && e.error.getErrorCode() !== -3) { this.failed = true; } })
          .width('100%').layoutWeight(1)
        Button('编辑文字或切换服务商').fontSize(14).backgroundColor(FIELD).fontColor(INK)
          .onClick(() => { this.url = ''; })
      }
    }.height('100%').width('100%').padding(12).backgroundColor(CARD)
  }
}

@Component
export struct MediaPlayer {
  @Prop source: string;
  @State private rate: number = 2;
  @State private duration: number = 0;
  @State private playedTime: number = 0;
  @State private playing: boolean = false;
  @State private failed: boolean = false;
  @State private looping: boolean = false;
  @State private muted: boolean = false;
  private ctrl: VideoController = new VideoController();
  private rates: PlaybackSpeed[] = [PlaybackSpeed.SPEED_FORWARD_0_50_X, PlaybackSpeed.Speed_Forward_0_75_X,
    PlaybackSpeed.Speed_Forward_1_00_X, PlaybackSpeed.Speed_Forward_1_25_X, PlaybackSpeed.SPEED_FORWARD_1_50_X,
    PlaybackSpeed.Speed_Forward_2_00_X, PlaybackSpeed.SPEED_FORWARD_3_00_X];
  private start: number = 0;
  private before: number = 2;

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
        Text('无法播放此资源，请返回原网页观看').fontColor(Color.White).layoutWeight(1)
      } else {
        Video({ src: this.source, currentProgressRate: this.rates[this.rate], controller: this.ctrl })
          .width('100%').layoutWeight(1).autoPlay(true).controls(true).muted(this.muted).loop(this.looping)
          .onPrepared((e) => { this.duration = e.duration; })
          .onUpdate((e) => { this.playedTime = e.time; })
          .onStart(() => { this.playing = true; }).onPause(() => { this.playing = false; })
          .onFinish(() => { this.playing = false; }).onError(() => { this.failed = true; })
          .parallelGesture(GestureGroup(GestureMode.Exclusive,
            TapGesture({ count: 2 }).onAction(() => this.toggle()),
            PanGesture({ direction: PanDirection.Horizontal, distance: 15 })
              .onActionStart(() => { this.start = this.playedTime; })
              .onActionEnd((e) => { this.seek(this.start + e.offsetX / 5); }),
            LongPressGesture({ duration: 450 }).onAction(() => { this.before = this.rate; this.rate = 5; })
              .onActionEnd(() => { this.rate = this.before; }).onActionCancel(() => { this.rate = this.before; })
          ))
      }
      Scroll() {
        Row({ space: 8 }) {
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

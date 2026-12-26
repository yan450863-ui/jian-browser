const INK: Resource = $r('app.color.ink');
const MUTED: Resource = $r('app.color.muted');
const FIELD: Resource = $r('app.color.field');
const CARD: Resource = $r('app.color.card');
const ACCENT: Resource = $r('app.color.accent');
const CHOSEN: Resource = $r('app.color.chosen');

interface Lesson {
  title: string;
  note: string;
  steps: string[];
}

const LESSONS: Lesson[] = [
  { title: '打开网页工具', note: '长按底栏右侧的菜单，直接打开工具页。', steps: ['长按菜单'] },
  { title: '新建标签', note: '长按数字会新建同一分组的标签，轻点可查看预览。', steps: ['长按标签数字'] },
  { title: '横滑切换标签', note: '在底栏上向左滑切到后一页，向右滑切到前一页。', steps: ['左滑底栏'] },
  { title: '跳回之前的页面', note: '长按返回箭头，只查看当前标签的历史。', steps: ['长按返回', '轻点山间小径'] },
  { title: '选择搜索引擎', note: '展开地址栏，再点左侧的搜索引擎图标。', steps: ['轻点地址栏', '轻点引擎图标'] },
  { title: '打开无痕标签', note: '无痕网页不会加入普通历史和恢复列表。', steps: ['轻点菜单', '轻点新建无痕'] },
  { title: '让网页悬浮', note: '普通网页可通过标签卡片的更多按钮悬浮，拖动浮窗标题可移动。', steps: ['轻点标签数字', '轻点更多', '轻点浮窗打开'] },
  { title: '收藏网页', note: '打开普通网页，点添加书签，再次操作可修改名称和文件夹。', steps: ['轻点菜单', '轻点添加书签'] },
  { title: '多选下载任务', note: '长按下载记录进入多选。移除记录后在已存文件中仍能找到文件。', steps: ['轻点菜单', '轻点下载', '长按山间小径.mp4'] },
  { title: '调整阅读样式', note: '打开阅读模式，可换字体、调字号和切换纸张颜色。', steps: ['长按菜单', '轻点阅读模式', '轻点A+'] },
  { title: '收集离线资料', note: '浏览同一站点时收集已打开的正文。点浮条上的停止就能结束。', steps: ['长按菜单', '轻点开始收集', '轻点停止'] },
  { title: '查看离线资料', note: '从目录打开文章，可在离线标签内前进、返回和切换原网页。', steps: ['轻点菜单', '轻点离线资料'] },
  { title: '选词翻译', note: '选中文字并点翻译，核对内容后再发送给选定的服务商。', steps: ['长按quiet', '轻点翻译', '轻点翻译成中文'] },
  { title: '查找视频和独立播放', note: '开启嗅探后播放网页视频，查看资源并选择播放。', steps: ['长按菜单', '轻点开启嗅探', '轻点查看资源', '轻点播放'] },
  { title: '切换电脑网页', note: '对当前标签切换桌面版。再点手机版即可恢复。', steps: ['长按菜单', '轻点电脑版'] },
  { title: '打开深色模式', note: '轻点菜单里的深色模式，点浅色模式恢复。', steps: ['轻点菜单', '轻点深色模式'] }
];

@Component
export struct Practice {
  @State private query: string = '';
  @State private selected: number = -1;
  @State private step: number = 0;
  @State private feedback: string = '';
  @State private completed: string[] = [];

  private select(index: number): void {
    this.selected = index;
    this.step = 0;
    this.feedback = '';
  }

  private act(verb: string): void {
    const lesson = LESSONS[this.selected];
    if (!lesson || this.step >= lesson.steps.length) { return; }
    if (lesson.steps[this.step].startsWith(verb)) {
      this.step++;
      this.feedback = '';
      if (this.step === lesson.steps.length && !this.completed.includes(lesson.title)) {
        this.completed = [...this.completed, lesson.title];
      }
    } else {
      this.feedback = '试试' + lesson.steps[this.step].slice(0, 2) + '高亮区域';
    }
  }

  @Builder
  private Exercise(lesson: Lesson) {
    Scroll() {
      Column({ space: 16 }) {
        Row() {
          Text(lesson.title).fontSize(19).fontColor(INK).fontWeight(FontWeight.Medium).layoutWeight(1)
          Button('返回目录').fontColor(INK).fontSize(14).backgroundColor(FIELD).onClick(() => this.select(-1))
        }.width('100%')
        Text(lesson.note).fontSize(15).lineHeight(24).fontColor(MUTED).width('100%')
        if (this.step < lesson.steps.length) {
          Text((this.step + 1) + ' / ' + lesson.steps.length + '　' + lesson.steps[this.step])
            .fontColor(INK).fontSize(17).width('100%')
          Row() {
            Text('演示').fontColor(MUTED).fontSize(13)
            Text(lesson.steps[this.step].slice(2)).width('70%').height(66).fontSize(17).fontWeight(FontWeight.Medium)
              .fontColor(Color.White).backgroundColor(ACCENT).textAlign(TextAlign.Center).borderRadius(18)
              .gesture(GestureGroup(GestureMode.Exclusive,
                PanGesture({ direction: PanDirection.Horizontal }).onActionEnd((event) => {
                  this.act(event.offsetX < -25 ? '左滑' : '右滑');
                }),
                LongPressGesture({ duration: 450 }).onAction(() => this.act('长按')),
                TapGesture().onAction(() => this.act('轻点'))))
          }.width('100%').justifyContent(FlexAlign.SpaceAround).padding(14).backgroundColor(FIELD).borderRadius(20)
          Text(this.feedback || '只在这里练习，不会访问网站或改动资料。').fontColor(MUTED).fontSize(13)
        } else {
          Text('已完成练习').fontSize(18).fontColor(ACCENT).fontWeight(FontWeight.Medium)
          Row({ space: 10 }) {
            Button('再练一次').fontColor(INK).backgroundColor(CHOSEN).onClick(() => this.select(this.selected))
            Button('下一项').backgroundColor(ACCENT).onClick(() => this.select((this.selected + 1) % LESSONS.length))
          }
        }
      }.width('100%').constraintSize({ maxWidth: 580 }).padding(16).backgroundColor(CARD).borderRadius(18)
    }.height('100%').width('100%').align(Alignment.Top)
  }

  build() {
    Column({ space: 12 }) {
      if (this.selected < 0) {
        TextInput({ placeholder: '搜索功能或手势', text: this.query }).height(40).backgroundColor(CARD).fontColor(INK)
          .cancelButton({ style: CancelButtonStyle.INPUT }).onChange((value: string) => { this.query = value; })
        Text('已练习 ' + this.completed.length + ' / ' + LESSONS.length + '　·　离线可用').fontSize(13).fontColor(MUTED).width('100%')
        List({ space: 7 }) {
          ForEach(LESSONS.filter((lesson: Lesson) => (lesson.title + lesson.note + lesson.steps.join(''))
            .toLowerCase().includes(this.query.trim().toLowerCase())), (lesson: Lesson) => {
            ListItem() {
              Row() {
                Text(lesson.title).fontColor(INK).layoutWeight(1).fontSize(16)
                Text(this.completed.includes(lesson.title) ? '再练一次' : '练习  ›').fontColor(ACCENT).fontSize(14)
              }.padding(16).width('100%').backgroundColor(CARD).borderRadius(15)
              .onClick(() => this.select(LESSONS.indexOf(lesson)))
            }
          }, (lesson: Lesson) => lesson.title)
        }.width('100%').layoutWeight(1)
      } else {
        this.Exercise(LESSONS[this.selected])
      }
    }.width('100%').height('100%')
  }
}

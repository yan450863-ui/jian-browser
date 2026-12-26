import { UIAbility, Want } from '@kit.AbilityKit';
import { window } from '@kit.ArkUI';
import { isWebUrl } from '../model/Address';

export default class EntryAbility extends UIAbility {
  onCreate(want: Want): void {
    this.acceptLink(want);
  }

  onNewWant(want: Want): void {
    this.acceptLink(want);
  }

  private acceptLink(want: Want): void {
    const uri = want.uri || '';
    if (want.action === 'ohos.want.action.viewData' && uri.length <= 4096 && isWebUrl(uri)) {
      AppStorage.setOrCreate('jianIncoming', uri);
    }
  }

  onWindowStageCreate(stage: window.WindowStage): void {
    stage.loadContent('pages/Index').catch(() => console.error('JianBrowser: failed to load start page'));
  }
}

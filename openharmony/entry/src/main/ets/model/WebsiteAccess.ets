import { abilityAccessCtrl, common, Permissions } from '@kit.AbilityKit';

export interface AccessRequest {
  permissions: Permissions[];
  label: string;
}

export function mediaAccess(resources: string[]): AccessRequest | undefined {
  const permissions: Permissions[] = [];
  const labels: string[] = [];
  for (const resource of resources) {
    if (resource === ProtectedResourceType.VIDEO_CAPTURE) {
      permissions.push('ohos.permission.CAMERA');
      labels.push('相机');
    } else if (resource === ProtectedResourceType.AUDIO_CAPTURE) {
      permissions.push('ohos.permission.MICROPHONE');
      labels.push('麦克风');
    } else {
      return undefined;
    }
  }
  if (!permissions.length) { return undefined; }
  return { permissions: permissions, label: labels.join('和') };
}

export async function systemAllows(context: common.UIAbilityContext, access: AccessRequest): Promise<boolean> {
  try {
    const manager = abilityAccessCtrl.createAtManager();
    const result = await manager.requestPermissionsFromUser(context, access.permissions);
    return result.authResults.length === access.permissions.length &&
      result.authResults.every((status: number) => status === abilityAccessCtrl.GrantStatus.PERMISSION_GRANTED);
  } catch { return false; }
}

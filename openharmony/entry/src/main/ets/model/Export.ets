import { fileIo as fs } from '@kit.CoreFileKit';
import { photoAccessHelper } from '@kit.MediaLibraryKit';
import { image } from '@kit.ImageKit';
import { util } from '@kit.ArkTS';
import { saveDestination } from './Library';

export async function selectWallpaper(): Promise<string> {
  const options = new photoAccessHelper.PhotoSelectOptions();
  options.MIMEType = photoAccessHelper.PhotoViewMIMETypes.IMAGE_TYPE;
  options.maxSelectNumber = 1;
  const result = await new photoAccessHelper.PhotoViewPicker().select(options);
  if (!result.photoUris.length) { return ''; }
  const file = await fs.open(result.photoUris[0], fs.OpenMode.READ_ONLY);
  let source: image.ImageSource | undefined;
  let bitmap: image.PixelMap | undefined;
  let packer: image.ImagePacker | undefined;
  try {
    source = image.createImageSource(file.fd);
    const size = (await source.getImageInfo()).size;
    if (!size.width || !size.height || size.width * size.height > 80000000) { throw new Error('size'); }
    const scale = Math.min(1, 1600 / Math.max(size.width, size.height));
    bitmap = await source.createPixelMap({ desiredSize: {
      width: Math.max(1, Math.round(size.width * scale)), height: Math.max(1, Math.round(size.height * scale))
    } });
    packer = image.createImagePacker();
    const data = await packer.packToData(bitmap, { format: 'image/jpeg', quality: 84 });
    return 'data:image/jpeg;base64,' + new util.Base64Helper().encodeToStringSync(new Uint8Array(data));
  } finally {
    await packer?.release().catch(() => {});
    await bitmap?.release().catch(() => {});
    await source?.release().catch(() => {});
    await fs.close(file);
  }
}

export async function savePdf(title: string, bytes: Uint8Array): Promise<boolean> {
  if (!bytes.length) { throw new Error('empty PDF'); }
  const target = await saveDestination(title + '.pdf');
  if (!target) { return false; }
  const output = await fs.open(target, fs.OpenMode.WRITE_ONLY | fs.OpenMode.TRUNC);
  try {
    let offset = 0;
    while (offset < bytes.byteLength) {
      const part = bytes.subarray(offset, Math.min(bytes.byteLength, offset + 262144));
      const written = await fs.write(output.fd, part.buffer.slice(part.byteOffset, part.byteOffset + part.byteLength));
      if (written <= 0) { throw new Error('incomplete PDF'); }
      offset += written;
    }
    await fs.fsync(output.fd);
    return true;
  } finally {
    await fs.close(output);
  }
}

import mp4 from 'libjianmp4.so';

@Concurrent
export function remux(input: number, output: number): boolean {
  return mp4.remux(input, output);
}

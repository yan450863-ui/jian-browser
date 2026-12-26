declare module 'libjianmp4.so' {
  interface Mp4Module {
    remux(input: number, output: number): boolean;
  }
  const mp4: Mp4Module;
  export default mp4;
}

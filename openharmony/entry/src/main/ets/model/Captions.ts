export interface Caption {
  start: number;
  end: number;
  text: string;
}

function timestamp(value: string): number {
  const fields = /^(?:(\d{1,3}):)?([0-5]\d):([0-5]\d)[.,](\d{3})$/.exec(value);
  if (!fields) { return -1; }
  return ((Number(fields[1] || 0) * 60 + Number(fields[2])) * 60 +
    Number(fields[3])) * 1000 + Number(fields[4]);
}

// Render plain text only. Skip WebVTT notes, styling and positioning directives.
export function readCaptions(source: string): Caption[] {
  const cues: Caption[] = [];
  const blocks = source.replace(/^\uFEFF/, '').replace(/\r\n?/g, '\n').trim().split(/\n[ \t]*\n+/);
  for (const block of blocks) {
    const lines = block.trim().split('\n');
    if (/^(WEBVTT|NOTE|STYLE|REGION)(\s|$)/.test(lines[0])) { continue; }
    const index = lines[0].includes('-->') ? 0 : 1;
    if (lines.length <= index + 1) { continue; }
    const timing = /^(\S+)\s+-->\s+(\S+)/.exec(lines[index].trim());
    if (!timing) { continue; }
    const start = timestamp(timing[1]);
    const end = timestamp(timing[2]);
    if (start < 0 || end <= start) { continue; }
    const content = lines.slice(index + 1).join('\n').slice(0, 2048)
      .replace(/<[^<>\n]{1,120}>/g, '').replace(/&lt;/g, '<').replace(/&gt;/g, '>')
      .replace(/&nbsp;/g, ' ').replace(/&amp;/g, '&').trim();
    if (content) { cues.push({ start: start, end: end, text: content }); }
    if (cues.length > 20000) { throw new Error('too many cues'); }
  }
  if (!cues.length) { throw new Error('no cues'); }
  return cues.sort((a: Caption, b: Caption) => a.start - b.start);
}

export function captionAt(cues: Caption[], time: number): string {
  let low = 0;
  let high = cues.length;
  while (low < high) {
    const mid = Math.floor((low + high) / 2);
    if (cues[mid].start <= time) { low = mid + 1; }
    else { high = mid; }
  }
  const cue = cues[low - 1];
  return cue && time < cue.end ? cue.text : '';
}

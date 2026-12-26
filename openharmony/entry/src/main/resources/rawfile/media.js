(() => {
  const results = [];
  const known = new Set();
  const include = (url, media) => {
    if (!url || url.length > 4096 || results.length >= 60 || known.has(url) || !/^https?:\/\//i.test(url)) return;
    if (!media && !/\.(mp4|m4v|webm|mov|m3u8|mp3|aac|ogg|wav)(?:$|[?#])/i.test(url)) return;
    if (media && (media.mediaKeys || media.srcObject)) return;
    known.add(url);
    results.push({
      url,
      height: media?.videoHeight || 0,
      duration: Number.isFinite(media?.duration) ? Math.floor(media.duration) : 0,
      media: Boolean(media)
    });
  };
  for (const player of document.querySelectorAll('video,audio')) {
    include(player.currentSrc || player.src, player);
    for (const source of player.querySelectorAll('source[src]')) {
      if (source.src !== player.currentSrc && !player.mediaKeys) include(source.src);
    }
  }
  for (const link of Array.from(document.links).slice(0,250)) include(link.href);
  return JSON.stringify(results);
})()

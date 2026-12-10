function time(minutes, seconds, fraction = '') {
  return Number(minutes) * 60_000 + Number(seconds) * 1000 + Number(fraction.padEnd(3, '0'));
}

export function parseLrc(source) {
  const offset = Number(source.match(/^\s*\[offset\s*:\s*([+-]?\d+)\]/im)?.[1] || 0);
  const entries = [];
  for (const row of source.split(/\r?\n/)) {
    const stamps = row.match(/^\s*(?:\[\d{1,3}:[0-5]\d(?:[.:]\d{1,3})?\])+/)?.[0];
    if (!stamps) continue;
    const content = row.slice(stamps.length).trim();
    const tags = [...content.matchAll(/<(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?>/g)];
    const text = content.replace(/<\d{1,3}:[0-5]\d(?:[.:]\d{1,3})?>/g, '');
    const times = [...stamps.matchAll(/\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?\]/g)];
    for (const [index, stamp] of times.entries()) {
      const start = Math.max(0, time(stamp[1], stamp[2], stamp[3]) + offset);
      let words = [];
      if (tags.length && index === 0) {
        const prefix = content.slice(0, tags[0].index);
        if (prefix) words.push({ start, text: prefix });
        for (const [wordIndex, tag] of tags.entries()) {
          const phrase = content.slice(tag.index + tag[0].length, tags[wordIndex + 1]?.index ?? content.length);
          if (phrase) words.push({ start: Math.max(start, time(tag[1], tag[2], tag[3]) + offset), text: phrase });
        }
      }
      entries.push({ start, text, words });
    }
  }
  return entries.sort((left, right) => left.start - right.start);
}

export function activeLine(lines, position) {
  let low = 0;
  let high = lines.length;
  while (low < high) {
    const middle = (low + high) >>> 1;
    if (lines[middle].start <= position) low = middle + 1;
    else high = middle;
  }
  return low - 1;
}

const initials = 'ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ';

export function matchesSong(song, term) {
  if (!term) return true;
  return includes([song.title, song.artist, song.album].join(' '), term);
}

export function includes(text, term) {
  const query = term.toLocaleLowerCase('ko').replace(/\s/g, '');
  if (!query) return true;
  const key = text.toLocaleLowerCase('ko').replace(/\s/g, '');
  return key.includes(query) || (/^[ㄱ-ㅎ]+$/.test(query) &&
    key.replace(/[가-힣]/g, c => initials[Math.floor((c.charCodeAt(0) - 44032) / 588)]).includes(query));
}

export function selectedTrackIds(sortedTracks, selected) {
  if (!selected.size) return [];
  const ids = [];
  for (const song of sortedTracks) if (selected.has(song.id)) ids.push(song.id);
  return ids;
}

// Toggling filtered results must not replace the user's selection from another search.
export function toggleVisible(selected, visible) {
  const clear = visible.every(song => selected.has(song.id));
  const next = new Set(selected);
  for (const song of visible) {
    if (clear) next.delete(song.id);
    else next.add(song.id);
  }
  return next;
}

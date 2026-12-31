import test from 'node:test';
import assert from 'node:assert/strict';
import { matchesSong, selectedTrackIds, toggleVisible } from '../src/music-filter.js';

const a = { id: 'a', title: '저녁의 온도', artist: '다온', album: 'City Lights' };
const b = { id: 'b', title: '달빛 아래', artist: '하은' };
const c = { id: 'c', title: '산책', artist: '다온' };

test('queue and library accept Hangul initials, spaces and Latin case', () => {
  for (const query of ['ㅈㄴㅇ ㅇㄷ', '저녁의온도', 'ㄷㅇ', 'CITY lights', '  ']) {
    assert.equal(matchesSong(a, query), true, query);
  }
  assert.equal(matchesSong(b, '저녁'), false);
  assert.equal(matchesSong(b, 'undefined'), false);
});

test('selection follows the list order and ignores missing songs', () => {
  const selected = new Set(['c', 'a', 'missing']);
  assert.deepEqual(selectedTrackIds([a, b, c], selected), ['a', 'c']);
  assert.deepEqual(selectedTrackIds([b, c, a], selected), ['c', 'a']);
  assert.deepEqual(selectedTrackIds([a, b], new Set()), []);
});

test('selecting or clearing a result preserves songs selected in another search', () => {
  const original = new Set(['c', 'b']);
  const result = [a, b, c].filter(song => matchesSong(song, '다온'));
  const selected = toggleVisible(original, result);
  assert.deepEqual(selected, new Set(['a', 'b', 'c']));
  assert.deepEqual(toggleVisible(selected, result), new Set(['b']));
  assert.deepEqual(toggleVisible(original, []), original);
  assert.deepEqual(original, new Set(['c', 'b']));
});

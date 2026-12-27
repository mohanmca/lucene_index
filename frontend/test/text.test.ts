import { expect, test } from 'bun:test';
import { daysAgo, lineNumbers, segments, shortFolder } from '../src/text';

test('segments keep all of the text', () => {
    expect(segments('one two', [[0, 3], [4, 7]])).toEqual([
        { text: 'one', hit: true }, { text: ' ', hit: false }, { text: 'two', hit: true },
    ]);
    expect(segments('abc', [])).toEqual([{ text: 'abc', hit: false }]);
    expect(segments('', [])).toEqual([]);
});

test('lineNumbers match the lines of the text', () => {
    expect(lineNumbers(9, 'a\nb\n')).toBe('9\n10\n11');
});

test('shortFolder keeps the end of the path', () => {
    expect(shortFolder('C:\\a\\b\\c\\d\\e\\F.java')).toBe('…\\b\\c\\d\\e');
    expect(shortFolder('src/F.java')).toBe('src');
});

test('daysAgo crosses months', () => {
    expect(daysAgo(7, new Date(2026, 2, 3))).toBe('2026-02-24');
});

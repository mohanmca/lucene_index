import { describe, expect, test } from 'bun:test';
import { EMPTY, extractFilters, fromParams, personName, toParams, withFilter } from '../src/query';

describe('extractFilters', () => {
    test('takes filters out of the text', () => {
        expect(extractFilters('type:code quicksort ext:.Java from:"Ann Lee" after:2026-01', true)).toEqual({
            text: 'quicksort ', filters: { type: 'code', ext: 'java', from: 'Ann Lee', after: '2026-01-01' },
        });
    });

    test('waits for a filter that is still being typed', () => {
        expect(extractFilters('from:an', false)).toEqual({ text: 'from:an', filters: {} });
        expect(extractFilters('from:ann ', false)).toEqual({ text: '', filters: { from: 'ann' } });
    });

    test('leaves code alone', () => {
        for (const text of ['type:string', 'std::vector  x', 'after:2026-02-31', 'const a:number', 'subtype:code']) {
            expect(extractFilters(text, true)).toEqual({ text, filters: {} });
        }
    });
});

describe('address', () => {
    test('survives a round trip', () => {
        const search = { q: 'a&b "c d"', mode: 'hybrid' as const, filters: { type: 'email', from: 'Zoë <z@example.com>' } };
        expect(fromParams(new URLSearchParams(toParams(search).toString()))).toEqual(search);
    });

    test('ignores nonsense', () => {
        expect(fromParams(new URLSearchParams('mode=x&type=y&after=z'))).toEqual(EMPTY);
    });

    test('drops a removed filter', () => {
        expect(toParams(withFilter({ ...EMPTY, filters: { ext: 'java' } }, 'ext', undefined)).toString()).toBe('');
    });
});

test('personName hides the address when there is a name', () => {
    expect(personName('Ann Lee <ann@example.com>')).toBe('Ann Lee');
    expect(personName('ann@example.com')).toBe('ann@example.com');
});

test('notes are a type', () => {
    expect(extractFilters('type:notes port', true)).toEqual({ text: 'port', filters: { type: 'note' } });
});

import { afterEach, beforeEach, expect, test } from 'bun:test';
import { readDraft, writeDraft } from '../src/drafts';

const stored = new Map<string, string>();

beforeEach(() => {
    stored.clear();
    Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: {
        getItem: (key: string) => stored.get(key) ?? null,
        setItem: (key: string, value: string) => stored.set(key, value),
        removeItem: (key: string) => stored.delete(key),
    } });
});
afterEach(() => Reflect.deleteProperty(globalThis, 'localStorage'));

test('new and existing notes have drafts of their own', () => {
    writeDraft(null, { text: 'new', was: null });
    writeDraft('/a.md', { text: 'changed', was: 'old' });
    expect(readDraft(null)).toEqual({ text: 'new', was: null });
    expect(readDraft('/a.md')).toEqual({ text: 'changed', was: 'old' });
    writeDraft(null, null);
    expect(readDraft(null)).toBeNull();
    expect(readDraft('/a.md')?.text).toBe('changed');
});

test('there is no draft without something to keep', () => {
    writeDraft(null, { text: '  \n', was: null });
    writeDraft('/a.md', { text: 'old', was: 'old' });
    expect(stored.size).toBe(0);
});

test('unusable storage does not get in the way', () => {
    stored.set('code-search.draft.', '{oops');
    expect(readDraft(null)).toBeNull();
    stored.set('code-search.draft.', '{"text": 5}');
    expect(readDraft(null)).toBeNull();
    Reflect.deleteProperty(globalThis, 'localStorage');
    expect(() => writeDraft(null, { text: 'x', was: null })).not.toThrow();
    expect(readDraft(null)).toBeNull();
});

import { describe, expect, test } from 'bun:test';
import { databaseNames, EMPTY, extractFilters, fromParams, personName, toParams, withFilter, withoutStrayTable } from '../src/query';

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

test('notes can be filtered by type, tag and status', () => {
    expect(extractFilters('kind:Question tag:#Memory status:open sleep', true)).toEqual({
        text: 'sleep', filters: { kind: 'question', tag: 'memory', status: 'open' },
    });
    // Common in YAML and HTTP code
    for (const text of ['kind:Deployment', 'status:200', 'kind:constructor']) {
        expect(extractFilters(text, true)).toEqual({ text, filters: {} });
    }
});

test('the automatic mode is left out of the address', () => {
    expect(toParams({ ...EMPTY, q: 'x' }).toString()).toBe('q=x');
    expect(fromParams(new URLSearchParams('q=x&mode=keyword')).mode).toBe('keyword');
});

describe('databases', () => {
    const databases = [
        { name: 'network-db', tables: ['hosts', 'Order Details'] }, { name: 'customer-db', tables: ['customers'] },
    ];

    test('are named with or without a space', () => {
        for (const text of ['db:network-db router', 'db: network-db router', 'router DB:Network-DB']) {
            expect(extractFilters(text, true, databases)).toEqual({ text: expect.stringMatching(/^router ?$/), filters: { db: 'network-db' } });
        }
        expect(extractFilters('db:network-db table:"order details" x', true, databases)).toEqual({
            text: 'x', filters: { db: 'network-db', table: 'Order Details' },
        });
    });

    test('that are unknown stay text, because code has such names too', () => {
        for (const text of ['db: connect()', 'db:other', 'table: striped', 'display table:cell']) {
            expect(extractFilters(text, true, databases)).toEqual({ text, filters: {} });
        }
    });

    test('a name that is still being typed stays', () => {
        expect(extractFilters('db: network-db', false, databases).filters).toEqual({});
        expect(extractFilters('db: network-db ', false, databases).filters).toEqual({ db: 'network-db' });
    });

    test('offer their own tables', () => {
        expect(databaseNames('table', databases, 'customer-db')).toEqual(['customers']);
        expect(databaseNames('table', databases)).toHaveLength(3);
        expect(withoutStrayTable({ db: 'customer-db', table: 'hosts' }, databases)).toEqual({ db: 'customer-db' });
        expect(withoutStrayTable({ db: 'network-db', table: 'hosts' }, databases)).toEqual({ db: 'network-db', table: 'hosts' });
    });
});

import { useEffect, useState } from 'preact/hooks';
import { search as runSearch, type SearchResponse } from './api';
import { Filters } from './Filters';
import { NoteForm, type Editing } from './NoteForm';
import { Preview } from './Preview';
import { EMPTY, fromParams, isEmpty, toParams, type Search } from './query';
import { remember } from './recent';
import { Results } from './Results';
import { SearchBox } from './SearchBox';
import { isTyping } from './text';
import { applyTheme, chosenTheme } from './theme';

interface Place {
    search: Search;
    open: string | null;
    line: number | null;
    /** Whether that line was asked for, rather than being where a search result starts. */
    source: boolean;
}

const CLOSED = { open: null, line: null, source: false };

function readAddress(): Place {
    const params = new URLSearchParams(location.search);
    return {
        search: fromParams(params), open: params.get('open'),
        line: Number(params.get('line')) || null, source: params.get('view') === 'source',
    };
}

function toAddress({ search, open, line, source }: Place): string {
    const params = toParams(search);
    if (open) {
        params.set('open', open);
        if (line) {
            params.set('line', String(line));
        }
        if (source) {
            params.set('view', 'source');
        }
    }
    const query = params.toString();
    return query ? `/?${query}` : '/';
}

export function App() {
    const [place, setPlace] = useState(readAddress);
    const [response, setResponse] = useState<SearchResponse | null>(null);
    const [error, setError] = useState(false);
    const [loading, setLoading] = useState(false);
    const [writing, setWriting] = useState<{ note: Editing } | null>(null);
    const [saved, setSaved] = useState<string | null>(null);
    const [revision, setRevision] = useState(0);
    // Only a changed note makes the preview load again, which loses the place in it
    const [edits, setEdits] = useState(0);
    const [theme, setTheme] = useState(chosenTheme);
    const [systemDark, setSystemDark] = useState(() => matchMedia('(prefers-color-scheme: dark)').matches);
    const { search, open, line, source } = place;
    const key = toParams(search).toString();

    useEffect(() => {
        const back = () => setPlace(readAddress());
        window.addEventListener('popstate', back);
        return () => window.removeEventListener('popstate', back);
    }, []);

    useEffect(() => {
        const system = matchMedia('(prefers-color-scheme: dark)');
        const change = () => setSystemDark(system.matches);
        system.addEventListener('change', change);
        return () => system.removeEventListener('change', change);
    }, []);

    useEffect(() => {
        if (isEmpty(search)) {
            setResponse(null);
            setError(false);
            return;
        }
        const request = new AbortController();
        setLoading(true);
        runSearch(search, request.signal).then(found => {
            setResponse(found);
            setError(false);
        }, () => {
            if (!request.signal.aborted) {
                setError(true);
            }
        }).finally(() => {
            if (!request.signal.aborted) {
                setLoading(false);
            }
        });
        document.title = search.q ? `${search.q} · Code Search` : 'Code Search';
        return () => request.abort();
    }, [key, revision]);

    useEffect(() => {
        const write = (event: KeyboardEvent) => {
            if (event.key.toLowerCase() === 'n' && !event.ctrlKey && !event.metaKey && !event.altKey && !isTyping(event)) {
                event.preventDefault();
                setWriting({ note: null });
            }
        };
        document.addEventListener('keydown', write);
        return () => document.removeEventListener('keydown', write);
    }, []);

    useEffect(() => {
        if (saved) {
            const timer = setTimeout(() => setSaved(null), 8000);
            return () => clearTimeout(timer);
        }
    }, [saved]);

    function go(next: Place) {
        const address = toAddress(next);
        if (address !== toAddress(place)) {
            history.pushState(null, '', address);
        }
        setPlace(next);
    }

    function changeSearch(next: Search) {
        remember(next.q);
        // Drops filters that were set to nothing
        go({ search: fromParams(toParams(next)), ...CLOSED });
    }

    const close = () => go({ ...place, ...CLOSED });
    const otherTheme = (theme ?? (systemDark ? 'dark' : 'light')) === 'dark' ? 'light' : 'dark';

    const scheme = theme ?? 'light dark';

    return (<>
        <div class="app" data-preview={open !== null} data-loading={loading}
            onKeyDown={event => { if (event.key === 'Escape' && open && !event.defaultPrevented) close(); }}>
            <header class="top">
                <a class="home" href="/" onClick={event => {
                    event.preventDefault();
                    go({ search: EMPTY, ...CLOSED });
                }}>Code Search</a>
                <SearchBox search={search} onSearch={changeSearch}
                    onOpen={(path, at) => go({ ...place, open: path, line: at, source: at !== null })}
                    onLeaveDown={() => document.querySelector<HTMLElement>('.result')?.focus()} />
                <button type="button" class="new-note" title="New note (N)"
                    onClick={() => setWriting({ note: null })}>New note</button>
                <button type="button" class="theme" onClick={() => {
                    applyTheme(otherTheme);
                    setTheme(otherTheme);
                }}>{otherTheme === 'light' ? 'Light theme' : 'Dark theme'}</button>
            </header>
            <Filters search={search} facets={response?.facets ?? null} onSearch={changeSearch} />
            <main>
                {error && <p class="error">The search didn’t work. Check that the app is running, then try again.</p>}
                {!error && response && !isEmpty(search) &&
                    <Results search={search} response={response} selected={open} onSearch={changeSearch}
                        onOpen={(path, at) => go({ ...place, open: path, line: at, source: false })} />}
                {!error && isEmpty(search) && <Start onSearch={changeSearch} />}
            </main>
            {open && <Preview path={open} line={line} source={source} q={search.q}
                scheme={scheme} revision={edits} onEdit={note => setWriting({ note })}
                onDeleted={() => { setRevision(revision + 1); close(); }} onClose={close} />}
        </div>
        {writing && <NoteForm note={writing.note} scheme={scheme} onClose={() => setWriting(null)}
            onSaved={path => {
                setWriting(null);
                setRevision(revision + 1);
                // A changed note is already open; a new one shouldn't get in the way of what is on screen
                setSaved(writing.note ? null : path);
                setEdits(writing.note ? edits + 1 : edits);
            }} />}
        <p class="saved" role="status">
            {saved && <>Note saved <button type="button" onClick={() => {
                go({ ...place, open: saved, line: null, source: false });
                setSaved(null);
            }}>Open</button></>}
        </p>
    </>);
}

function Start({ onSearch }: { onSearch: (search: Search) => void }) {
    const examples: [string, Search][] = [
        ['Newest email', { ...EMPTY, filters: { type: 'email' } }],
        ['Recently changed code', { ...EMPTY, filters: { type: 'code' } }],
        ['Open questions', { ...EMPTY, filters: { status: 'open' } }],
        ['Notes', { ...EMPTY, filters: { type: 'note' } }],
        ['Documents', { ...EMPTY, filters: { type: 'document' } }],
    ];
    return (
        <section class="start">
            <div class="ways-out">
                {examples.map(([label, search]) => (
                    <button key={label} type="button" onClick={() => onSearch(search)}>{label}</button>
                ))}
            </div>
            <h2>Narrow it down as you type</h2>
            <dl>
                <dt><code>type:code</code></dt><dd>code, document, note, email or database</dd>
                <dt><code>ext:java</code></dt><dd>one kind of file</dd>
                <dt><code>from:ann</code></dt><dd>email from a person</dd>
                <dt><code>tag:maven</code></dt><dd>notes with a tag; <code>kind:question</code> and <code>status:open</code> work too</dd>
                <dt><code>db:name</code></dt><dd>one database from the settings; then <code>table:</code> lists its tables</dd>
                <dt><code>after:2026-01</code></dt><dd>since a day, month or year; <code>before:</code> works too</dd>
                <dt><code>"exact phrase"</code></dt><dd>words next to each other; <code>-word</code> leaves a word out</dd>
            </dl>
        </section>
    );
}

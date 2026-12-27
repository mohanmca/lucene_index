import { useEffect, useState } from 'preact/hooks';
import { search as runSearch, type SearchResponse } from './api';
import { Filters } from './Filters';
import { Preview } from './Preview';
import { EMPTY, fromParams, isEmpty, toParams, type Search } from './query';
import { remember } from './recent';
import { Results } from './Results';
import { SearchBox } from './SearchBox';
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
    }, [key]);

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

    return (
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
                scheme={theme ?? 'light dark'} onClose={close} />}
        </div>
    );
}

function Start({ onSearch }: { onSearch: (search: Search) => void }) {
    const examples: [string, Search][] = [
        ['Newest email', { ...EMPTY, filters: { type: 'email' } }],
        ['Recently changed code', { ...EMPTY, filters: { type: 'code' } }],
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
                <dt><code>type:code</code></dt><dd>code, document or email</dd>
                <dt><code>ext:java</code></dt><dd>one kind of file</dd>
                <dt><code>from:ann</code></dt><dd>email from a person</dd>
                <dt><code>after:2026-01</code></dt><dd>since a day, month or year; <code>before:</code> works too</dd>
                <dt><code>"exact phrase"</code></dt><dd>words next to each other; <code>-word</code> leaves a word out</dd>
            </dl>
        </section>
    );
}

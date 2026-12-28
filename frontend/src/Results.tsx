import type { NoteInfo, Result, SearchResponse } from './api';
import { Marked } from './Marked';
import { filterLabel, FILTER_NAMES, KINDS, personName, STATUSES, withFilter, type Search } from './query';
import { formatDate, lineNumbers, shortFolder } from './text';

interface Props {
    search: Search;
    response: SearchResponse;
    selected: string | null;
    onOpen: (path: string, line: number | null) => void;
    onSearch: (search: Search) => void;
}

/** Said only when the highlights don't already show it. */
function reason(result: Result): string | null {
    if (result.matchedIn.includes('content')) {
        return null;
    }
    if (result.matchedIn.includes('name')) {
        return { email: 'Matched in subject', note: 'Matched in title', code: 'Matched in file name',
            document: 'Matched in file name', database: 'Matched in title' }[result.category];
    }
    if (result.matchedIn.includes('tags')) {
        return 'Matched in tags';
    }
    return result.matchedIn.includes('meaning') ? 'Similar meaning' : null;
}

/** Such as "Open · #maven #java". The type is shown elsewhere. */
export function describe({ status, tags }: NoteInfo): string {
    return [status && STATUSES[status], tags.map(tag => `#${tag}`).join(' ')].filter(Boolean).join(' · ');
}

function moveFocus(event: KeyboardEvent) {
    const step = event.key === 'ArrowDown' ? 1 : event.key === 'ArrowUp' ? -1 : 0;
    if (step) {
        event.preventDefault();
        const items = [...document.querySelectorAll<HTMLElement>('.result')];
        const next = items.indexOf(document.activeElement as HTMLElement) + step;
        (next < 0 ? document.querySelector<HTMLElement>('.search-box input') : items[next])?.focus();
    }
}

export function Results({ search, response, selected, onOpen, onSearch }: Props) {
    const { results, total, indexing } = response;
    const byMeaning = response.mode !== 'keyword' && search.q !== '';
    const wordsFound = results.some(result => result.matchedIn.some(where => where !== 'meaning'));
    const active = FILTER_NAMES.filter(name => search.filters[name]);

    if (results.length === 0) {
        // Preparing rows for search by meaning would take far too long
        const rowsByMeaning = search.mode === 'semantic' && (search.filters.db || search.filters.type === 'database');
        return (
            <section class="nothing">
                <h2>Nothing found{search.q && <> for “{search.q}”</>}</h2>
                {indexing && <p>Files are still being indexed, so it may turn up soon.</p>}
                {rowsByMeaning && <p>Databases can only be searched by their words.</p>}
                {(active.length > 0 || (search.q && search.mode === 'keyword')) && <p>Try one of these:</p>}
                <div class="ways-out">
                    {active.map(name => (
                        <button key={name} type="button" onClick={() => onSearch(withFilter(search, name, undefined))}>
                            Remove “{filterLabel(name, search.filters[name] ?? '')}”
                        </button>
                    ))}
                    {rowsByMeaning && (
                        <button type="button" onClick={() => onSearch({ ...search, mode: 'keyword' })}>
                            Search by words instead
                        </button>
                    )}
                    {search.q && search.mode === 'keyword' && !search.filters.db && search.filters.type !== 'database' && (
                        <button type="button" onClick={() => onSearch({ ...search, mode: 'semantic' })}>
                            Search by meaning instead
                        </button>
                    )}
                </div>
            </section>
        );
    }

    return (
        <section aria-label="Results" onKeyDown={moveFocus}>
            <p class="summary" role="status">
                {byMeaning
                    ? `${search.mode === 'auto' && !wordsFound ? 'Nothing has all of these words. ' : ''}The ${results.length} closest`
                    : `${total.toLocaleString()} ${total === 1 ? 'result' : 'results'}`}
                {total > results.length && `, showing the first ${results.length}`}
                {indexing && ' · still indexing, so some may be missing'}
            </p>
            {results.map(result => {
                const email = result.category === 'email';
                return (
                    <button key={result.path} type="button" class="result" aria-current={result.path === selected}
                        onClick={() => onOpen(result.path, result.snippet.line)}>
                        <span class="title">
                            <strong><Marked text={result.title} ranges={result.titleHighlights} /></strong>
                            <span class="tag">{result.row ? 'row' : result.extension ?? (KINDS[result.note?.kind ?? ''] ?? result.category).toLowerCase()}</span>
                            {result.date && <time dateTime={result.date}>{formatDate(result.date, email)}</time>}
                        </span>
                        <span class="origin" title={email ? result.person ?? '' : result.row ? '' : result.path}>
                            {email
                                ? <>{personName(result.person ?? '')} · {result.folder}</>
                                : result.row ? `${result.row.database} · ${result.row.table}`
                                : result.note ? describe(result.note) : <code>{shortFolder(result.path)}</code>}
                            {result.attachments.length > 0 && ` · Attached: ${result.attachments.join(', ')}`}
                            {reason(result) && <em>{reason(result)}</em>}
                        </span>
                        {result.snippet.text && (
                            <span class={`snippet ${result.category}`}>
                                {result.category === 'code' && (
                                    <span class="numbers">{lineNumbers(result.snippet.line, result.snippet.text)}</span>
                                )}
                                <span class="lines">
                                    <Marked text={result.snippet.text} ranges={result.snippet.highlights} />
                                </span>
                            </span>
                        )}
                    </button>
                );
            })}
        </section>
    );
}

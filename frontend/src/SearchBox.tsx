import { useEffect, useRef, useState } from 'preact/hooks';
import { listDatabases, suggest, type Database, type Suggestion } from './api';
import { CHOICES, databaseNames, extractFilters, filterLabel, FILTER_NAMES, personName, withoutStrayTable, type FilterName, type Search } from './query';
import { recentSearches } from './recent';
import { isTyping } from './text';

type Option =
    | { group: 'Recent'; label: string; run: string }
    | { group: 'Filters' | 'People'; label: string; detail?: string; filter: [FilterName, string] }
    | { group: 'Code' | 'Notes' | 'Files' | 'Rows' | 'Email'; label: string; detail: string; path: string; line: number | null };

interface Props {
    search: Search;
    onSearch: (search: Search) => void;
    onOpen: (path: string, line: number | null) => void;
    onLeaveDown: () => void;
}

const WAIT_MS = 80;
/** A filter with known values that is being typed at the end. */
const CHOICE = /(?:^|\s)(?:(type|kind|status):(\S*)|(db|table):\s?("[^"]*|[^"\s]*))$/i;
const FROM = /(?:^|\s)from:"?([^"\s]*)$/i;

function toOption(suggestion: Suggestion): Option {
    const { kind, label, detail, path, line } = suggestion;
    if (kind === 'person') {
        return { group: 'People', label: personName(label), detail: label, filter: ['from', label] };
    }
    const group = kind === 'symbol' ? 'Code' : kind === 'note' ? 'Notes' : kind === 'file' ? 'Files'
        : kind === 'row' ? 'Rows' : 'Email';
    return { group, label, detail: detail ?? '', path: path ?? '', line };
}

/** Suggestions that don't need the server. */
function localOptions(text: string, databases: Database[], chosen: string | undefined): Option[] {
    const typed = text.trim().toLowerCase();
    const filter = CHOICE.exec(text);
    if (filter) {
        const name = (filter[1] ?? filter[3])?.toLowerCase() as FilterName;
        const start = (filter[2] ?? filter[4])?.toLowerCase().replace('"', '') ?? '';
        if (name === 'db' || name === 'table') {
            return databaseNames(name, databases, chosen)
                .filter(value => value.toLowerCase().includes(start))
                // The very name comes first, and then those that start the same
                .sort((a, b) => rank(b, start) - rank(a, start))
                .slice(0, 12)
                .map(value => ({
                    group: 'Filters', label: value, filter: [name, value],
                    detail: name === 'table' ? 'Table' : counted(databases.find(database => database.name === value)?.tables.length ?? 0),
                }));
        }
        return Object.entries(CHOICES[name] ?? {})
            .filter(([value]) => value.startsWith(start))
            .map(([value, label]) => ({ group: 'Filters', label, detail: `${name}:${value}`, filter: [name, value] }));
    }
    return recentSearches()
        .filter(q => q.toLowerCase().includes(typed) && q.toLowerCase() !== typed)
        .slice(0, typed ? 3 : 8)
        .map(q => ({ group: 'Recent', label: q, run: q }));
}

const rank = (name: string, start: string) =>
    name.toLowerCase() === start ? 2 : name.toLowerCase().startsWith(start) ? 1 : 0;
const counted = (tables: number) => tables === 1 ? '1 table' : `${tables} tables`;

export function SearchBox({ search, onSearch, onOpen, onLeaveDown }: Props) {
    const [text, setText] = useState(search.q);
    const [open, setOpen] = useState(false);
    const [active, setActive] = useState(-1);
    const [suggestions, setSuggestions] = useState<Suggestion[]>([]);
    const [databases, setDatabases] = useState<Database[]>([]);
    const input = useRef<HTMLInputElement>(null);
    const naming = /(?:^|\s)(?:db|table):/i.test(text);

    useEffect(() => setText(search.q), [search.q]);

    useEffect(() => {
        const focus = (event: KeyboardEvent) => {
            if ((event.key === '/' && !isTyping(event)) || (event.key.toLowerCase() === 'k' && (event.ctrlKey || event.metaKey))) {
                event.preventDefault();
                input.current?.focus();
                input.current?.select();
            }
        };
        document.addEventListener('keydown', focus);
        return () => document.removeEventListener('keydown', focus);
    }, []);

    // Again when they are needed, because tables turn up while databases are read for the first time
    useEffect(() => {
        listDatabases().then(setDatabases, () => { /* db: then finds nothing to suggest */ });
    }, [naming]);

    // After from:, only people make sense
    const from = FROM.exec(text)?.[1];
    const asked = from ?? (CHOICE.test(text) ? '' : text.trim());

    useEffect(() => {
        if (!open || !asked) {
            setSuggestions([]);
            return;
        }
        const request = new AbortController();
        const timer = setTimeout(() => {
            suggest(asked, request.signal).then(setSuggestions, () => { /* typing goes on without suggestions */ });
        }, WAIT_MS);
        return () => {
            clearTimeout(timer);
            request.abort();
        };
    }, [asked, open]);

    const options = [
        ...(from === undefined ? localOptions(text, databases, search.filters.db) : []),
        ...suggestions.filter(s => from === undefined || s.kind === 'person').map(toOption),
    ];
    const shown = open && options.length > 0;
    // Part of a database or table name is not worth searching for, so Enter takes the best match
    const first = /(?:^|\s)(?:db|table):\s?"?[^"\s]+$/i.test(text) ? 0 : -1;
    const current = active >= 0 && active < options.length ? active : options.length ? first : -1;

    function close() {
        setOpen(false);
        setActive(-1);
    }

    function submit() {
        const { text: q, filters } = extractFilters(text, true, databases);
        close();
        setText(q.trim());
        onSearch({ ...search, q: q.trim(), filters: withoutStrayTable({ ...search.filters, ...filters }, databases) });
    }

    function type(value: string) {
        const { text: rest, filters } = extractFilters(value, false, databases);
        setText(rest);
        setOpen(true);
        setActive(-1);
        if (Object.keys(filters).length) {
            onSearch({ ...search, filters: withoutStrayTable({ ...search.filters, ...filters }, databases) });
        }
    }

    function choose(option: Option) {
        close();
        if ('run' in option) {
            setText(option.run);
            onSearch({ ...search, q: option.run });
        } else if ('filter' in option) {
            const [name, value] = option.filter;
            // What was typed led to this filter, so the filter replaces it
            const typed = CHOICE.test(text) ? CHOICE : FROM.test(text) ? FROM : null;
            const rest = typed ? text.replace(typed, '') : '';
            setText(rest);
            onSearch({ ...search, q: rest.trim(), filters: withoutStrayTable({ ...search.filters, [name]: value }, databases) });
        } else {
            onOpen(option.path, option.line);
        }
    }

    function keyDown(event: KeyboardEvent) {
        const option = options[current];
        if (event.key === 'ArrowDown' && !shown) {
            event.preventDefault();
            onLeaveDown();
        } else if (event.key === 'ArrowDown') {
            event.preventDefault();
            setActive(current + 1 < options.length ? current + 1 : -1);
        } else if (event.key === 'ArrowUp' && shown) {
            event.preventDefault();
            setActive(current >= 0 ? current - 1 : options.length - 1);
        } else if (event.key === 'Enter') {
            event.preventDefault();
            shown && option ? choose(option) : submit();
        } else if (event.key === 'Tab' && shown && option && 'filter' in option) {
            event.preventDefault();
            choose(option);
        } else if (event.key === 'Escape') {
            close();
        } else if (event.key === 'Backspace' && !text) {
            const last = FILTER_NAMES.filter(name => search.filters[name]).at(-1);
            if (last) {
                onSearch({ ...search, filters: { ...search.filters, [last]: undefined } });
            }
        }
    }

    return (
        <div class="search-box">
            <div class="search-field" onClick={() => input.current?.focus()}>
                {FILTER_NAMES.map(name => {
                    const value = search.filters[name];
                    return value && (
                        <button key={name} type="button" class="chip" title={`Remove filter ${name}:${value}`}
                            onClick={() => onSearch({ ...search, filters: { ...search.filters, [name]: undefined } })}>
                            {filterLabel(name, value)}<span aria-hidden="true">×</span>
                        </button>
                    );
                })}
                <input ref={input} type="text" value={text} placeholder="Search code, documents, notes and email"
                    role="combobox" aria-label="Search" aria-expanded={shown} aria-controls="suggestions"
                    aria-autocomplete="list" aria-activedescendant={current >= 0 ? `option-${current}` : undefined}
                    autocomplete="off" spellcheck={false}
                    onInput={event => type(event.currentTarget.value)}
                    onFocus={() => setOpen(true)} onBlur={close} onKeyDown={keyDown} />
                <kbd>/</kbd>
            </div>
            <ul id="suggestions" class="suggestions" role="listbox" aria-label="Suggestions" hidden={!shown}>
                {options.map((option, i) => (
                    <li key={`${option.group}-${option.label}-${i}`} id={`option-${i}`} role="option"
                        aria-selected={i === current} data-first={option.group !== options[i - 1]?.group}
                        // Before the input loses focus and closes the list
                        onMouseDown={event => { event.preventDefault(); choose(option); }}>
                        <span class="group">{option.group}</span>
                        <span class="label">{option.label}</span>
                        <span class="detail">{'detail' in option ? option.detail : ''}</span>
                        <kbd>{'filter' in option ? 'Tab' : 'Enter'}</kbd>
                    </li>
                ))}
            </ul>
        </div>
    );
}

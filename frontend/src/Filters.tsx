import type { Facet, SearchResponse } from './api';
import { KINDS, personName, STATUSES, TYPES, withFilter, type FilterName, type Mode, type Search } from './query';
import { daysAgo } from './text';

interface Props {
    search: Search;
    facets: SearchResponse['facets'] | null;
    onSearch: (search: Search) => void;
}

const MODES: [Mode, string, string][] = [
    ['auto', 'Automatic', 'Finds the words you typed, and also the meaning for questions and when nothing has all of the words'],
    ['keyword', 'Words', 'Finds only the words you typed'],
    ['semantic', 'Meaning', 'Finds the closest in meaning, even with other words'],
    ['hybrid', 'Both', 'Combines both'],
];
const PERIODS: [string, number][] = [['Past week', 7], ['Past month', 30], ['Past year', 365]];

export function Filters({ search, facets, onSearch }: Props) {
    function group(title: string, name: FilterName, values: Facet[], label: (value: string) => string,
        someHaveNone = false) {
        const chosen = search.filters[name];
        if (values.length === 0 || (values.length === 1 && !chosen && !someHaveNone)) {
            return null; // nothing to choose between
        }
        return (
            <fieldset>
                <legend>{title}</legend>
                {values.map(({ value, count }) => (
                    <button key={value} type="button" class="filter" aria-pressed={value === chosen} title={value}
                        // The tables on offer are those of the chosen database
                        onClick={() => onSearch(withFilter(name === 'db' ? withFilter(search, 'table', undefined) : search,
                            name, value === chosen ? undefined : value))}>
                        <span>{label(value)}</span>
                        {count !== null && <span class="count">{count.toLocaleString()}</span>}
                    </button>
                ))}
            </fieldset>
        );
    }

    // Rows have no date
    const rowsOnly = search.filters.db !== undefined || search.filters.type === 'database';
    return (
        <nav class="filters" aria-label="Filters">
            <fieldset>
                <legend>Match by</legend>
                {MODES.map(([mode, label, explanation]) => (
                    <button key={mode} type="button" class="filter" aria-pressed={search.mode === mode}
                        title={explanation} onClick={() => onSearch({ ...search, mode })}>
                        <span>{label}</span>
                    </button>
                ))}
            </fieldset>
            {facets && group('Source', 'type', facets.category, value => TYPES[value] ?? value)}
            {facets && group('File type', 'ext', facets.extension, value => `.${value}`)}
            {facets && group('Database', 'db', facets.database, value => value, true)}
            {facets && (rowsOnly || search.filters.table)
                && group('Table', 'table', facets.table, value => value, true)}
            {facets && group('Note type', 'kind', facets.kind, value => KINDS[value] ?? value, true)}
            {facets && group('Status', 'status', facets.status, value => STATUSES[value] ?? value, true)}
            {facets && group('Tag', 'tag', facets.tag, value => `#${value}`, true)}
            {facets && group('From', 'from', facets.person, personName)}
            {facets && (!rowsOnly || search.filters.after) && group('Date', 'after', PERIODS.map(([, days]) => ({ value: daysAgo(days), count: null })),
                value => PERIODS.find(([, days]) => daysAgo(days) === value)?.[0] ?? value)}
        </nav>
    );
}

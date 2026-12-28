export type Range = [start: number, end: number];

export interface Segment {
    text: string;
    hit: boolean;
}

/** Cuts text into matching and other parts. Expects ranges in order and without overlaps. */
export function segments(text: string, ranges: Range[]): Segment[] {
    const result: Segment[] = [];
    let position = 0;
    for (const [start, end] of ranges) {
        if (start > position) {
            result.push({ text: text.slice(position, start), hit: false });
        }
        result.push({ text: text.slice(start, end), hit: true });
        position = end;
    }
    if (position < text.length) {
        result.push({ text: text.slice(position), hit: false });
    }
    return result;
}

/** The ranges that touch a part of the text, counted from where that part starts. */
export function rangesWithin(ranges: Range[], start: number, end: number): Range[] {
    return ranges.filter(([from, to]) => from < end && to > start)
        .map(([from, to]) => [Math.max(from, start) - start, Math.min(to, end) - start]);
}

/** Whether a key press belongs to text that is being written, so that it can't be a shortcut. */
export function isTyping(event: KeyboardEvent): boolean {
    return event.target instanceof Element && event.target.closest('input, textarea, dialog') !== null;
}

export function lineNumbers(first: number, text: string): string {
    const count = text.split('\n').length;
    return Array.from({ length: count }, (_, i) => first + i).join('\n');
}

/** The folder of a file, shortened from the left because the end says most. */
export function shortFolder(path: string, keep = 4): string {
    const parts = path.split(/[\\/]/).slice(0, -1);
    const separator = path.includes('\\') ? '\\' : '/';
    return (parts.length > keep ? `…${separator}` : '') + parts.slice(-keep).join(separator);
}

export function formatDate(iso: string, withTime = false): string {
    return new Date(iso).toLocaleString(undefined, withTime
        ? { dateStyle: 'medium', timeStyle: 'short' } : { dateStyle: 'medium' });
}

export function daysAgo(days: number, today = new Date()): string {
    const date = new Date(today.getFullYear(), today.getMonth(), today.getDate() - days);
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

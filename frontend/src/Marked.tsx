import { segments, type Range } from './text';

/** Text with its matches marked. Everything is plain text, whatever a file or email contains. */
export function Marked({ text, ranges }: { text: string; ranges: Range[] }) {
    return <>{segments(text, ranges).map((part, i) => part.hit ? <mark key={i}>{part.text}</mark> : part.text)}</>;
}

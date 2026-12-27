const KEY = 'code-search.theme';

export type Theme = 'light' | 'dark';
export type ColorScheme = Theme | 'light dark';

/** The theme that was chosen here, or null to follow the system. index.html applies it before the page is drawn. */
export function chosenTheme(): Theme | null {
    try {
        const stored = localStorage.getItem(KEY);
        return stored === 'light' || stored === 'dark' ? stored : null;
    } catch {
        return null;
    }
}

export function applyTheme(theme: Theme): void {
    document.documentElement.style.colorScheme = theme;
    try {
        localStorage.setItem(KEY, theme);
    } catch {
        // Storage can be full or switched off; the choice then lasts until the page is reloaded
    }
}

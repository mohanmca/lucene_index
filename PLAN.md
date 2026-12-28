# Code Search: plan

Based on the requirements in `prompt.md` and the design notes in `usablity.md`, built on the current `pom.xml`:
Java 25, Spring Boot 4.2.1, Lucene 10.6.1, JGit 8.0.0. The existing dependencies stay; each phase lists what it adds.

## Where things stand

| # | Requirement | Status | What is missing |
|---|---|---|---|
| 1 | Latest Spring Boot | Done | |
| 2 | Index code and files with Lucene | Mostly | Code, Markdown and text are in; PDF and Office files are phase 4 |
| 3 | Single page with typeahead | Done | |
| 4 | Everything configured in YAML | Done | |
| 5 | Index folder, website and Git history | Partly | Folder only. `GitService` reads commits, but nothing calls it |
| 6 | Filter by code or document | Done | Also by email, file type, sender and date |
| 7 | Maven build | Done | |
| 8 | Plan in markdown | Done | This file |
| 9 | Search Outlook email, with configurable folders | Built | For classic Outlook. Still needs a trial with a real Outlook; see phase 5 |
| 10 | PowerShell for email if there is no API | Built | `outlook-classic.ps1` |
| + | `usablity.md` | Mostly | The polish listed in phase 6 |
| + | `RESULT_PREVIEW_PLAN.md` | Done | Highlighting inside the rendered page, and the plan's later enhancements |
| + | `capture_requirement_plan.md` | Mostly | **Save as Note** and pinning; see phase 7 |
| + | Search SQLite databases | Done | Phase 8 |
| + | Java Vector API and Lucene vector search | Done | |
| + | TypeScript frontend built with Bun | Done | |

## Phase 1: YAML configuration, and local access only

**Done:** `application.yml`, folders, Outlook settings, and answering only on this computer. The rest of the sample below
arrives with the phase that uses it.

- Replace `application.properties` with `application.yml`, bound to a validated `@ConfigurationProperties` record.
- **Listen on this computer only** (`server.address: 127.0.0.1`). Today the app accepts connections from the
  network with no login, so anyone who can reach port 8080 can search the index. This must land before email. (Done)
- Remove the Thymeleaf settings that only repeat defaults.

```yaml
server:
  address: 127.0.0.1
  port: 8080
codesearch:
  index-path: ./index
  sources:
    folders:
      - ./repo
    websites:
      - url: https://example.com/docs
        max-pages: 200
    git:
      - path: ./repo
        max-commits: 1000
    outlook:
      enabled: false              # opt in
      folders: [inbox, sentitems] # the default
      since: 365d
      refresh: 15m
  types:
    code: [java, py, js, ts, cpp, c, h, html, css, php]
    document: [md, txt, adoc, pdf, docx, pptx, xlsx]
  search:
    max-results: 50
```

## Phase 2: One index for all sources

**Done,** except that websites and Git history arrive with phase 4. Words are indexed first and vectors in the background,
because embedding 100 MB takes far longer than indexing its words.

- Merge `IndexingService` into `CodeSearchService`, which duplicates it, leaving one indexing path.
- Give every document common fields: `source` (folder, website, git, outlook), `category` (code, file, commit, email),
  `title`, `person`, `date` and `path`. Filters, facets and result cards all depend on these.
- Only re-index what changed, using a stored content hash. Today every start re-embeds everything:
  120 JDK files (107,000 lines) took 125 seconds.
- Remove items that have disappeared, one source at a time, so one source being offline doesn't drop its results.
- Index in the background, so the page is usable while indexing runs.
- Skip `.git`, `node_modules`, `target` and very large files.

## Phase 3: Better matching

**Done.** Every word of a query now has to match, where one used to be enough.

- Replace `StandardAnalyzer` for content with one that also splits on dots and camelCase and keeps the original word.
  Prototyped on 10.6.1: `lucene`, `config` and `file` then match `org.apache.lucene...`, `LuceneConfig` and `readFileContent`.
- Parse queries with `SimpleQueryParser`, so input such as `foo(` can't cause a syntax error.
- Understand filters typed in the query: `type:code`, `from:alex`, `ext:pdf`, `after:2026-01`.
- Return highlighted snippets with their location and the reason for the match (file name, body, attachment, meaning).
- Adds: `lucene-highlighter`.

## Phase 4: Git history, documents and websites

- **Git:** index each commit message with its author, date and hash. Record branch and last author for code files.
- **Documents:** text and Markdown directly; PDF per page, PowerPoint per slide and Excel per sheet, so a result can
  say "Page 4" or "Sheet: Q3_Forecast". Word files have no fixed pages, so they show the nearest heading.
- **Websites:** fetch pages over http/https, staying on the configured host, up to `max-pages`, respecting `robots.txt`
  and pausing between requests.
- Adds: `jsoup` (web pages and HTML email), Apache PDFBox, Apache POI.

## Phase 5: Outlook email

**Built for classic Outlook,** which the client has: configurable folders, reading only what changed, removing deleted mail,
and keyword, semantic and hybrid search. Tested with a made-up mailbox. **Next: a trial with a real classic Outlook.**

### How it works

- `src/main/resources/scripts/outlook-classic.ps1` reads Outlook directly, with no extra sign-in and for any account
  Outlook has. The Java app runs it every `refresh` and indexes what it returns.
- **Folders:** Inbox and Sent Items by default. Standard names work whatever language Outlook is in; paths such as
  `Inbox/Projects` also work. A folder that can't be read is reported by name and keeps its mail; the rest still update.
- **Updates:** the app compares message IDs and change times with the index, then reads only new and changed messages.
  Deleted messages, and those from folders taken off the list, leave the index.
- **Indexed:** subject, sender, recipients, date, attachment names and body text.

### Trial at the client

- Run the script's check mode first (see the README). It changes nothing and prints no mail.
- Run the app as the signed-in Windows user, not as a service or as administrator.
- Company policy can get in the way: blocked PowerShell scripts, or an Outlook warning when another program reads mail.
- Watch how long the first read of a large mailbox takes.

### Still to do

- Attachment contents, using phase 4's document reading, and grouping messages by conversation.
- `jpackage` can build a Windows installer that includes Java, so the client installs nothing else.
- The new Outlook, if ever needed: a second script calling Microsoft Graph, writing the same format.
- One installation serves one person's mail. Sharing it would need logins and per-person results.

### Privacy

- Off until enabled, and read-only: the app can't send, change or delete mail.
- The app never sees a password. Mail contents are never written to the log.
- The index holds readable copies of your mail. Keep it out of Git and shared folders, and rely on disk encryption (BitLocker).
  Turning Outlook off removes its mail from the index at the next start.
- Embeddings are computed inside the app, so mail isn't sent to any AI service.

## Phase 6: Search page (`usablity.md`)

**The first part is done,** along with recent searches, ways out of an empty result, dark mode and `prefers-reduced-motion`.
Different from the plan below: suggestions come from the search index itself (about 10 ms, and never out of step with it)
instead of a separate suggester index. **Still open:** thread counts, syntax colours, pinned searches, "Did you mean",
excluding a sender or folder, opening in the original app, and a density switch.

**First: finding things quickly**

- **Typeahead:** suggestions grouped into Recent, People, Files, Code and Emails. `GET /suggest?q=` uses Lucene's
  `AnalyzingInfixSuggester` with the phase 3 analyzer. With the standard one, `search` finds `SearchService` but misses `CodeSearchService`.
- **Keyboard:** `/` or `Ctrl+K` to focus, arrows to move, `Tab` to accept a filter, `Enter` to open, `Escape` to close.
- **Filters:** Source, Person, Time range and Type, with counts. Active filters show as chips that can be removed with one click.
- **Result cards per type:** email (sender, date, thread count, attachments), code (path, line numbers, surrounding lines),
  files (folder, modified date, page or sheet).
- **Side preview** with matches highlighted, keeping the result list and scroll position.
- The address bar holds the search, so it can be bookmarked and the Back button works.

**Then: polish**

- Before typing: recent searches, pinned searches and recently opened items, stored in the browser.
- No results: show the active filters with one-click ways to widen, and "Did you mean".
- Quick actions: copy link, open in the original app, exclude this sender, folder or repo.
- Skeleton placeholders, a density switch, dark mode, and respect for `prefers-reduced-motion`.

**Approach**

- Preact with TypeScript, still bundled by Bun. Plain DOM code gets hard to maintain with this many linked parts.
- Email and web content is untrusted: show it as escaped text only, never as HTML, and load no remote images.
- Target: suggestions within 100 ms, measured in a test.
- Delete `style.css`; the page only uses `styles.css`.
- Adds: `lucene-suggest`, `lucene-facet`, `preact`, `highlight.js`.

**Left out for now:** "Channels" (there is no chat source), and "Unread emails" as a filter, because read status goes stale between updates.

## Checks for every phase

- `mvn package` runs the Java tests, the TypeScript type check and the frontend tests.
- New tests: YAML binding, changed and deleted files, a small Git repository, a local test website, sample documents,
  filters and suggestions.
- Email tests use made-up messages in the scripts' JSON format, never real mail. The classic Outlook script can't be tested
  on the development machine; it needs a test machine with classic Outlook, or a trial at the client.
- Try each phase in the running app.

## Open questions

1. **Website or Git address?** The plan reads "website (https, http url)" as web pages to crawl.
   If it means a Git address to clone, phase 4 needs cloning instead, which JGit can do.

## Order

1 and 2 come first, because everything else builds on them. 3, 4 and 5 are independent of each other, except that reading
attachments needs 4. Phase 6 can start after 3 and gains each source as it arrives.

## Phase 7: Personal notes (`capture_requirement_plan.md`)

**The first two steps are done:** quick capture, editing, deleting and searching, with one Markdown file per note; and
tags, five note types, an open or answered status, filters for them, and answering questions by words and meaning together.
Different from that plan:

- `N` opens the form instead of `Ctrl+Shift+K`, which opens the console in Firefox and duplicates the tab in Edge.
- The first line is the title, so that text is all that a note needs.
- Deleting moves the file to a trash folder.

**Next, in this order:**

1. **Save as Note** for text selected in the source view, keeping the excerpt along with the file and line.
2. Pinning.

Reminders and flashcards are left out for now.

## Phase 8: SQLite databases

**Done,** except for what is listed under Later. Several SQLite files can be searched next to everything else. Each file gets a name in `application.yml`,
and that name is what people search by: `db:network-db router`. The databases are only read, never changed.

### Settings

```yaml
codesearch:
  sources:
    databases:
      - name: network-db              # what db: finds; lower case, digits and dashes
        file: C:/data/network.db
        exclude: [audit_log, users.password_hash]   # tables, or single columns
        titles: [hosts.hostname]      # optional: the column that names a row
      - name: customer-db
        file: C:/data/customers.db
    database-refresh: 15m
    max-rows-per-table: 100000
```

All tables are searched unless they are excluded, including tables that are added later. Two databases with the same name
stop the app at the start with a clear message. A file that is missing only gives a warning, and what was indexed from it
stays.

### Searching

- `db:` works like the other filters: typed, clicked on the left, shown as a chip, and kept in the address.
- Typing `db:` lists the names from the settings at once, and more letters narrow the list: `db:net` offers `network-db`.
  A space after the colon is fine too, as in `db: network-db`. `Tab` or `Enter` picks a name.
- With a database chosen, `table:` lists its tables in the same way.
- Without a filter, rows appear among the other results, marked with their database and table: `network-db · hosts`.
- `type:database` searches all databases and nothing else.

### How a row becomes a result

- Each row is one result. Its text is one `column: value` line for every column, so column names can be searched as well.
- The title is the column from `titles`, or else a column called `name`, `title` or similar, or else the table with the row number.
- The preview shows the row as a table of columns and values.
- Images and other binary values are left out, and very long texts are cut.
- Views, and the internal tables that SQLite keeps for itself, are skipped.
- Rows have no date of their own, so `after:` and `before:` leave them out.

### Reading the files

- `org.xerial:sqlite-jdbc` is the only new dependency. It brings SQLite along, so nothing has to be installed.
- Files are opened read-only, and with a wait of five seconds in case another program is writing. Rows are read 1000 at a
  time with no lock in between, so other programs can write too.
- A database in WAL mode keeps recent changes in a `-wal` file beside it, and these are read as well. Without that file,
  nobody has the database open, and it is opened as unchanging so that SQLite leaves no files of its own beside it.
- SQLite doesn't record when a row changed. If the file and its `-wal` are the same as last time, nothing is read. Otherwise
  the rows are read and compared by a checksum, and only changed ones are indexed again. The first look after a start
  always reads everything, so changed settings count.
- Rows are told apart by SQLite's own row number, which is the same as an integer primary key. Tables without one
  (`WITHOUT ROWID`) use their primary key, and are left out if that is excluded.

### Size and privacy

- Search by meaning is off for databases at first. Preparing a text costs about 0.2 seconds of processor time, so 100,000
  rows would take hours of it. It can become a setting per database, for tables with real text in them.
- A table with more rows than the limit is indexed up to the limit, with a warning that names it.
- The index holds readable copies of the rows. Leave out columns with passwords, tokens or personal data with `exclude`.

### Later

- Following foreign keys from the preview to related rows.
- Search by meaning, as a setting per database.

This is about searching databases that already exist. Where notes are kept is a separate matter: they stay Markdown files,
although `PERSONAL_KNOWLEDGE_ENGINE_REQUIREMENTS.md` proposes a database for them.

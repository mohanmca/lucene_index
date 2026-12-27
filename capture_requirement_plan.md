# Personal Notes and Quick Capture

Capture useful knowledge before you forget it and make it easy to find later. Aim to save a note in **under 10 seconds**. Only the note content is required. The user can add a title, tags, project and other details later.

## Use cases

The following examples show what someone might save and how they could retrieve it.

### 1. Capture a technical solution

**Maven missing class after refactoring**

Running `mvn clean spring-boot:run` resolved the compilation error in this project.

Tags — `maven`, `java`, `troubleshooting`

Later, search for “How did I fix the missing class error?”

### 2. Capture an idea

**Adaptive memory game difficulty**

Increase difficulty based on recall accuracy and response time. Reintroduce frequently missed items.

Tags — `memory_games`, `idea`, `learning`

Later, search for “What ideas did I have for improving memory games?”

### 3. Save something you learned

**Difference between keyword and semantic search**

Keyword search finds matching terms. Semantic search finds related meanings. Hybrid search combines both.

Tags — `lucene`, `learning`, `AI`

Later, search for “How does semantic search work?”

### 4. Record a design decision

**Why we selected Lucene**

We wanted embedded search, offline operation, vector search and minimal infrastructure.

Tags — `architecture`, `decision`, `lucene`

Later, search for “Why did we choose Lucene over Elasticsearch?”

### 5. Capture a useful command

**Find the process using port 8080**

```powershell
Get-NetTCPConnection -LocalPort 8080 | Select-Object LocalAddress, LocalPort, OwningProcess
```

Tags — `windows`, `powershell`, `commands`

Later, search for “How do I find which application is using a port?”

### 6. Maintain a personal learning journal

**What I learned today**

- Learned how Lucene vector indexing works.
- Understood why embeddings are useful.
- Need to explore document chunking further.

Tags — `journal`, `learning`

Later, search for “What did I learn about AI last month?”

### 7. Capture unanswered questions

**How does human memory consolidation work?**

Investigate the relationship between sleep, repetition and long-term memory.

Tags — `question`, `research`, `memory`

Status — Open

Later, search for “What questions have I not answered yet?”

### 8. Capture knowledge directly from search results

1. Select a useful paragraph or code snippet in an indexed document or source file.
2. Click **Save as Note**.
3. Add your own explanation alongside the excerpt.
4. Review the automatically captured source file, line number and date.
5. Save the note to the knowledge base.

## Proposed Quick Capture interface

```text
┌──────────────────────────────────────────────────────┐
│  + Quick Capture                                  ×  │
├──────────────────────────────────────────────────────┤
│  Title                                               │
│  [ How to improve Lucene search accuracy          ]  │
│                                                      │
│  Type                                                │
│  [ Learning ▼ ]                                      │
│                                                      │
│  Note                                                │
│  ┌────────────────────────────────────────────────┐  │
│  │ Combining keyword and semantic search          │  │
│  │ helps retrieve relevant documents even        │  │
│  │ when the exact terminology is forgotten.      │  │
│  └────────────────────────────────────────────────┘  │
│                                                      │
│  Tags     [lucene] [search] [AI] [+]                 │
│  Project  [lucene_index ▼]                           │
│  Source   SearchService.java:120                     │
│                                                      │
│  ☐ Remind me to review this                          │
│  ☐ Create a flashcard                                │
│                                                      │
│                         [Cancel]  [Save Ctrl+Enter]  │
└──────────────────────────────────────────────────────┘
```

## Suggested note types

| Type | Purpose |
|---|---|
| Idea | Something worth exploring |
| Learning | Something newly understood |
| Solution | A problem and its resolution |
| Question | Something to investigate |
| Decision | A choice and its reasoning |
| Journal | Personal observations and experiences |
| Snippet | Reusable code or commands |
| Mistake | Lessons from past mistakes |
| Reference | Useful external information |
| Insight | Connections between existing knowledge |

## First implementation priorities

1. Open Quick Capture with **Ctrl + Shift + K** anywhere in the application. Save with **Ctrl + Enter**.
2. Provide a Markdown editor with a rendered preview.
3. Record timestamps automatically and allow optional tags.
4. Save selected search result content as a note with a link back to the source.
5. Support editing, deleting, pinning and bookmarking notes.
6. Automatically index notes using the existing Lucene keyword and semantic search.
7. Search personal notes alongside code, documents and emails.
8. Store notes as individual Markdown files for portability and backup.

Review reminders and flashcard creation are optional extensions shown in the mockup. Keep the basic capture flow usable without either feature.

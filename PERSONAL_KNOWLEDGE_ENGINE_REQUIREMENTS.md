# Personal Knowledge Engine

**Status** — Proposed requirements for extending the existing Lucene code search application.

## 1. Purpose

Build a private, local-first application that helps people capture what they learn, find it again, recall it without assistance, and improve it as their understanding changes. A person should be able to go from a source document to a reusable lesson and back to the original evidence.

The five goals are to make capture easy, find information by meaning even when the exact words are forgotten, reuse experience, retain important knowledge through practice, and continually correct and connect what is known.

### Existing foundation

The Spring Boot application already provides Lucene keyword, semantic and hybrid search, local BGE embeddings, file-type filtering, a web interface and optional classic Outlook indexing. It indexes selected source code and text formats, including Markdown. The configured source folders include `memory_games` and `gohiringtrends`. Outlook indexing is currently disabled.

The features below describe the proposed product. Example records, relationships and dashboard numbers are illustrative.

## 2. Use cases

| Use case | Example question | Desired result |
|---|---|---|
| Personal memory | What did I learn about multithreading last year? | Find dated notes, examples and reviews. |
| Problem solving | Have I encountered this exception before? | Retrieve earlier incidents, attempted fixes and the solution. |
| Decision history | Why did we choose PostgreSQL over MongoDB? | Show the decision, alternatives, trade-offs and supporting sources. |
| Knowledge discovery | How do memory games relate to spaced repetition? | Show related concepts and the evidence connecting them. |
| Learning retention | What have I learned but forgotten to review? | Offer a prioritized review queue. |
| Cross-project learning | Where have I implemented a similar feature before? | Find relevant implementations across repositories. |
| Meeting intelligence | What decisions were made about the payment architecture? | Link decisions to meeting notes and emails. |
| Research | What have I learned about AI agents? | Collect related sources, summaries and open questions. |
| Mistake prevention | What mistakes have I repeatedly made in my projects? | Group similar incidents and surface preventive actions. |
| Knowledge gaps | What should I learn next about distributed systems? | Suggest topics based on unanswered questions and weak recall. |
| Personal journal | What were my biggest challenges and accomplishments this year? | Produce a dated overview linked to journal entries. |
| Knowledge transfer | How does this project work? | Explain the architecture using project documentation and code references. |

## 3. Continuous learning cycle

```mermaid
flowchart LR
    A[Capture] --> B[Organize]
    B --> C[Search]
    C --> D[Understand]
    D --> E[Practice]
    E --> F[Retain]
    F --> G[Improve]
    G --> A
```

For example, after fixing a build failure, save the error, root cause and verified fix. Link the entry to the relevant code and turn the lesson into a recall question. When the problem recurs, retrieve the entry, check if the solution still applies and update it while preserving its history.

## 4. Functional requirements

### 4.1. Capture and organize knowledge

Provide a **Quick Capture** action to save a thought, excerpt, URL or lesson immediately. Allow the user to add tags, a project, a source reference and related concepts during capture or later.

| Source | Knowledge to capture |
|---|---|
| Git repositories | Implementations, documentation and engineering examples |
| PDFs and ebooks | Books, research papers and technical references |
| Word, Excel and PowerPoint | Documents, tables and presentations |
| Outlook | Discussions, decisions and explanations |
| Browser bookmarks | Useful websites and articles |
| YouTube transcripts | Tutorials and lectures from available transcripts |
| Personal notes | Thoughts, observations, ideas and journal entries |
| ChatGPT conversations | Explanations and previous solutions from user-provided exports |
| Screenshots | Text extracted by OCR and a link to the original image or diagram |
| Voice notes | Recorded ideas and searchable transcripts |
| Git commit history | How and why implementations evolved |

Allow users to select sources and exclusions. Refresh the index when files are added, changed or removed. Preserve enough metadata to reopen the original source and locate the relevant passage.

### 4.2. Search and rediscover

- Make hybrid search the default and retain keyword and semantic modes. Support exact identifiers, error messages and natural-language descriptions.
- Filter by source, project, file type, date, topic and tag. Highlight matching passages and provide previews and links to originals.
- Let users bookmark results, save searches and turn useful passages into notes or knowledge cards.
- Surface older relevant material, including lessons that have not been visited recently.

### 4.3. Knowledge cards

Each card should capture one reusable lesson. Support editing, tags, source references, related concepts, confidence, version history and review scheduling. Keep the learner's recall rating separate from confidence in the information.

#### Example card

**Why use hybrid search?**

Keyword search works well for exact identifiers. Semantic search helps find conceptually related information. Combining them helps when you remember the concept but forget the terminology.

| Field | Example value |
|---|---|
| Tags | Lucene, AI, Search, Architecture |
| Source | `SearchService.java` |
| Related concepts | Embeddings, BM25, Ranking |
| Confidence | Verified |
| Last reviewed | Today |
| Next review | In 7 days |

### 4.4. Ask questions using local sources

Use retrieval-augmented generation (RAG) to retrieve relevant Lucene passages and generate an answer using a local language model. Include clickable references for supported claims, identify conflicting evidence and state when the available sources are insufficient.

Example questions include the following.

- How does authentication work across my projects?
- What have I learned about memory retention?
- Which solutions have I tried for performance problems, and what happened?
- Can you explain this concept using examples from my own code?
- Where do my notes contradict each other?

### 4.5. Practice and retention

Support manually created and automatically generated flashcards, multiple-choice questions, fill-in-the-blank exercises, concept recall, code comprehension challenges and scenario-based questions. Explore reusing suitable exercises from `memory_games`.

Show the prompt before revealing the answer. Allow the learner to attempt recall, inspect the answer and source, rate recall and correct a flawed card. Record the outcome and calculate the next review using an adaptive scheduler such as FSRS.

| Review | Illustrative interval |
|---|---|
| First | 1 day |
| Second | 3 days |
| Third | 7 days |
| Fourth | 14 days |
| Fifth | 30 days |
| Sixth | 90 days |

Actual intervals should adapt to recall performance. The table illustrates the idea and does not prescribe a fixed FSRS schedule.

### 4.6. Knowledge graph

Connect notes, cards, concepts, projects and sources through links and backlinks. Let users explore relationships across subjects, see why a connection was suggested, and confirm or correct it.

```mermaid
graph TD
    A[Human Memory] --> B[Spaced Repetition]
    A --> C[Active Recall]
    A --> D[Forgetting Curve]
    B --> E[Memory Games]
    C --> E
    E --> F[Personal Knowledge Engine]
    F --> G[Semantic Search]
    G --> H[Lucene]
    G --> I[Embeddings]
    H --> J[Code Search]
    J --> K[GoHiringTrends]
```

### 4.7. Experience journal

Provide a searchable record of problems, decisions, experiments and outcomes. Offer these prompts when recording a solved problem.

1. What happened?
2. What was the root cause?
3. What did I try?
4. What worked?
5. What should I do differently next time?
6. How can I prevent recurrence?

Surface related entries when similar problems appear. Allow users to revise a solution when later evidence changes their understanding.

### 4.8. Knowledge gaps and improvement

Identify opportunities for further learning from the following signals.

- Frequently searched topics with little documentation.
- Questions with no useful search results.
- Concepts repeatedly missed during recall exercises.
- Outdated or contradictory notes.
- Important material that has never been reviewed.
- Topics started and subsequently abandoned.

Show the evidence behind each suggestion. Let users add it to a learning backlog, dismiss it or resolve it by improving a note or completing a review.

## 5. Dashboard and daily routine

The home page should make search, capture and the next useful learning activity immediately accessible.

```text
MY KNOWLEDGE ENGINE
------------------------------------------------------------
[ Search or ask anything... ]                [ Quick Capture ]

12,450 documents     842 knowledge cards     126 topics

TODAY'S LEARNING
12 cards due for review                      [ Start Review ]
 3 concepts need improvement
 5 new connections discovered

CONTINUE LEARNING
Java Concurrency       ████████░░  80%
Machine Learning       █████░░░░░  50%
Distributed Systems    ███░░░░░░░  30%

REDISCOVER
Something you learned six months ago...

RECENT KNOWLEDGE
• Understanding Lucene vector search
• Lessons from building memory games
• Technical decisions in GoHiringTrends

Search | Notes | Review | Graph | Journal | Insights
```

Explain how each progress measure is calculated. For example, show the percentage of attempted cards recalled successfully over a stated period alongside the attempt count.

### Suggested 10-minute daily session

| Activity | Quantity |
|---|---|
| Answer due review questions | 5 |
| Revisit a forgotten idea | 1 |
| Reflect on a previous mistake | 1 |
| Explore a newly discovered connection | 1 |
| Consider a suggested topic to learn | 1 |

Use available material and let the learner skip, correct or save items during the session.

## 6. Proposed technical architecture

| Component | Technology | Purpose |
|---|---|---|
| Backend | Spring Boot | Existing application and APIs |
| Search | Apache Lucene | Keyword, semantic and hybrid retrieval |
| Embeddings | Existing BGE model with ONNX Runtime | Local meaning-based retrieval |
| Document extraction | Apache Tika | PDF, Word, Excel and PowerPoint text extraction |
| Durable knowledge storage | SQLite or PostgreSQL | Notes, cards, relationships, versions and review history |
| Local AI | Ollama and Spring AI | Grounded question answering and summarization |
| Review scheduling | FSRS | Adaptive spaced repetition |
| Knowledge graph | Cytoscape.js | Interactive concept exploration |
| File monitoring | Java WatchService | Automatic index updates |
| Frontend | Existing TypeScript and Bun | Search and learning dashboard |
| OCR | Tesseract | Text extraction from images |

### Data durability and privacy

- Keep original knowledge, annotations, relationships and learning history in durable storage with backups. Rebuilding the Lucene index must preserve user-created data and review schedules.
- Keep the application local-first. Keep private documents, email, embeddings and generated answers on the user's machine by default.
- Treat the index and backups as sensitive because they can contain readable copies of private sources. Keep optional sources such as Outlook under user control.
- Preserve links to original evidence and distinguish user-authored material from generated suggestions.

## 7. Implementation roadmap

P0 covers the first usable learning cycle. P1 deepens understanding and connects material. P2 supports ongoing discovery.

| Phase | Deliverables | Priority |
|---|---|---|
| 1. Capture | Personal notes, quick capture, bookmarks, tags, PDF indexing | P0 |
| 2. Retrieve | Hybrid search by default, advanced filters, highlighting, saved searches | P0 |
| 3. Retain | Knowledge cards, active recall, spaced repetition | P0 |
| 4. Understand | Local AI, summaries, question answering with citations | P1 |
| 5. Connect | Related knowledge, backlinks, knowledge graph | P1 |
| 6. Improve | Knowledge gaps, learning analytics, mistake journal | P1 |
| 7. Discover | Daily insights, forgotten knowledge, unexpected connections | P2 |

### First release acceptance criteria

1. Capture a lesson with a tag and source link, restart the app and retrieve it.
2. Find a relevant passage in a sample PDF or repository using an exact term and a paraphrased query. Filter the results and reopen the original source.
3. Save a search, bookmark a result and create an editable card linked to the passage.
4. Complete a recall exercise, rate the answer and confirm the updated review date survives a restart.
5. Rebuild the index and verify that notes, bookmarks, cards, source references and review history remain available.

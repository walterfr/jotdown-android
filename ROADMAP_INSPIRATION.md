# Jotdown — Roadmap de Inspiração Externa

Registro conciso de ideias inspiradas em **Fluster**, **Quire / Bookbinder Studio**, **InkStead** e **PDF Blood** avaliadas para evolução do Jotdown.

> [!NOTE]
> **`github.com/TheGobbo/quire` e `bookbinder.party/studio` são o mesmo projeto.**
> **Quire** é o motor/repositório open-source; **Bookbinder Studio** é a interface web construída sobre ele.

---

## 1. Fluster (`flusterapp.com`)

### O que o Jotdown já tem
- Notas atômicas (**Fichas**) vinculadas à página de origem (`Source: Page X`) com autosalvamento.
- Metadados acadêmicos via **DOI** e **ISBN**.
- Busca integrada nas anotações, fichamentos e no texto do PDF.
- Organização por status de leitura (**Para Ler**, **Lendo**, **Lido**) e **Metas de Pesquisa**.
- Exportação de PDF com anotações e desenhos gravados nas páginas.

### O que adotar
- **Callouts Markdown e blocos estruturados** em `AnnotationSheet.kt` (ex.: `> [!quote]`, `> [!question]`, `> [!note]`).
- **Filtros facetados na busca global** (por status, meta, tag, autor, ano, tipo de nota ou documento).
- **Vínculos bidirecionais nota ↔ DOI/página** (navegar da ficha direto ao trecho/página e ver todas as fichas vinculadas a um DOI ou página).
- **Rascunho manuscrito rápido (scratchpad)** anexado ao contexto da ficha/nota.
- **Exportação Markdown com YAML frontmatter** compatível com RAG, Obsidian e Zotero em `ExportUtil.kt`.

### Explicitamente fora de escopo
- Motor MDX em Rust (**Conundrum**).
- Matemática simbólica e plotagem 2D/3D.

---

## 2. Quire / Bookbinder Studio (`github.com/TheGobbo/quire` · `bookbinder.party/studio`)

### O que o Jotdown já tem
- Leitura e anotação de PDFs offline no dispositivo.
- Leitor de texto (`TextReader.kt`) e gerenciamento local da biblioteca.
- Exportação local de PDFs anotados sem dependência de servidor externo.

### O que adotar
- **Imposição de livreto/cadernos** (Folio, Quarto, Octavo + correção de *creep*) em `PdfBookletUtil.kt`.
- **Utilitários em lote**: conversão para escala de cinza (*grayscale*) e recorte automático (*auto-crop*).
- **Mesclar e dividir PDFs por intervalo de páginas** em `PdfRangeMergeUtil.kt`.
- **Importação de `.epub` e `.docx`** indo além do suporte atual em `TextReader.kt`.
- **Filosofia *local-first*** reforçada: processamento de documentos e exportações inteiramente no dispositivo, sem nuvem obrigatória.

### Explicitamente fora de escopo
- Ornamentos tipográficos e capitulares (*drop caps*).
- Marcas de costura (*sewing marks*).
- Calibração avançada de impressora.
- Exportação para Typst ou InDesign.

---

## 3. InkStead (`github.com/alhammadialihameed/InkStead`)

### O que o Jotdown já tem
- Anotações manuscritas em PDF/margens, traço Bézier suave (`StrokeSmoothingUtil.kt`), predição de stylus (`StylusMotionPredictor.kt`), formas (`ShapeRecognitionUtil.kt`), borracha e laço.
- Leitor e notas Markdown locais (`TextReader.kt`) + exportação com frontmatter YAML (`ExportUtil.kt`).
- Armazenamento *local-first* e sincronização *self-hosted* via WebDAV (`WebDavSyncUtil.kt`).

### O que adotar
- **Perfis de ponta de caneta (Esferográfica vs Tinteiro)** em `StrokeSmoothingUtil.kt` (priorizado agora).
- **`[[wikilinks]]` entre notas/fichas e documentos** (ex.: `[[doc#p12]]`) — avaliar depois.
- **Suporte nativo a `.epub` (leitura + anotação)** — avaliar depois (converge com item do Quire/Bookbinder Studio).
- **Notas Markdown como arquivos locais abertos + tarefas (`- [ ]`)** em pasta sincronizada (Syncthing/Obsidian) — avaliar depois.

### Explicitamente fora de escopo
- Core compartilhado em Rust (só compensaria em port multiplataforma iOS/iPadOS/Desktop).

---

## 4. PDF Blood (`github.com/walterfr/pdfblood`)

Motor/leitor de PDF próprio em **Blood puro (`0.0.30`)**, licença **MIT**, sem PDFium/MuPDF (`1,3 MB` APK, cold start `0,4–0,6s`, rolagem `90 fps` no `TB361FU` via renderização em faixas/tiles na GPU).

### Pontos fortes relevantes para o Jotdown
- Suporte amplo a formatos que `PdfRenderer` sofre ou não cobre: JPEG 2000/HTJ2K, JBIG2, fax CCITT (G3/G4), CMYK/ICC/Lab, transparência/blend/gradientes de malha, camadas opcionais e recuperação de XRef corrompido.
- PDFs protegidos por senha (RC4 e AES, 40–256 bits).
- Seleção/cópia de texto, links internos/externos e sumário clicáveis, além de busca ignorando acentos, maiúsculas, hífens e quebras de linha.
- Suíte de testes em `tools/test/` (comparação visual/texto, senhas, imagens e PDFs corrompidos).

### Bloqueios / limites para adoção direta
- **F-Droid:** compilar exige Blood `0.0.30` (pré-1.0, muda rápido) + NDK `30.0.14904198`, quebrando o build reprodutível atual do F-Droid (`.so` pré-compilado não é aceito).
- **Compatibilidade:** Android 9+ (`minSdk 28`) e `arm64-v8a` apenas; o Jotdown publica `minSdk 26` + `armeabi-v7a`.
- **Somente leitura:** não substitui `PDFBox-Android` em `PdfSplitUtil`, `PdfRangeMergeUtil`, `PdfBookletUtil`, `PdfFlattenUtil`, `PdfVectorExportUtil` e `PdfPageTemplateUtil`.

### Estratégia recomendada
- **Curto prazo (`FOSS + Full`):** aproveitar algoritmos/testes em Kotlin (ex.: busca ignorando hífens de fim de linha em `TextMatchUtil.kt` e corpus de PDFs problemáticos).
- **Médio prazo (`Full`, arm64 / API 28+):** prototipar camada `PdfRenderEngine` com `pdfblood` opcional via JNI apenas para leitura/texto/busca/links/senhas, mantendo `PdfRenderer` como fallback e `PDFBox` para edição/exportação.
- **Longo prazo (`FOSS`):** reavaliar adoção completa quando o compilador Blood estabilizar e puder entrar como receita no F-Droid.

---

## 5. Tabela Priorizada de Implementação

| Prioridade | Item | Origem | Status | Esforço | Flavor sugerido | Arquivos-alvo |
|---:|---|---|---|---|---|---|
| 1 | Exportação Markdown com YAML frontmatter (RAG/Obsidian/Zotero) | Fluster | Implementado (`v3.6.0`) | Baixo–Médio | `FOSS + Full` | `app/src/main/kotlin/br/com/jotdown/util/ExportUtil.kt` |
| 2 | Mesclar/dividir PDFs por intervalo de páginas | Quire / Bookbinder Studio | Implementado (`v3.6.0`) | Baixo–Médio | `FOSS + Full` | `app/src/main/kotlin/br/com/jotdown/util/PdfRangeMergeUtil.kt` |
| 3 | Imposição de livreto/cadernos (Folio/Quarto/Octavo + *creep*) | Quire / Bookbinder Studio | Implementado (`v3.6.0`) | Médio | `FOSS + Full` | `app/src/main/kotlin/br/com/jotdown/util/PdfBookletUtil.kt` |
| 4 | Perfis de ponta de caneta (Esferográfica vs Tinteiro) | InkStead | Implementado (`v3.7.0`) | Baixo | `FOSS + Full` | `StrokeSmoothingUtil.kt`, `ReaderScreen.kt`, `ReaderToolsBar.kt` |
| 5 | Callouts Markdown e blocos estruturados | Fluster | Implementado (`v3.7.0`) | Baixo | `FOSS + Full` | `app/src/main/kotlin/br/com/jotdown/ui/screens/reader/AnnotationSheet.kt` |
| 6 | Vínculos bidirecionais nota ↔ DOI/página | Fluster | Implementado (`v3.7.0` — link DOI + util) | Médio | `FOSS + Full` | `NoteLinkUtil.kt`, `MetadataSheet.kt` |
| 7 | Filtros facetados/estruturados na busca global | Fluster | Implementado (`v3.7.0` / `year:` em `v3.7.1`) | Médio | `FOSS + Full` | `LibrarySearchFilterUtil.kt`, `LibraryViewModel.kt`, `DocumentDao.kt` |
| 8 | Utilitários em lote: escala de cinza + *auto-crop* | Quire / Bookbinder Studio | Backlog | Médio | `Pro / Full` | `PdfBookletUtil.kt` / novo helper PDF |
| 9 | Rascunho manuscrito rápido anexado ao contexto da nota | Fluster | Backlog | Médio–Alto | `Pro / Full` | `AnnotationSheet.kt`, canvas de anotação |
| 10 | Importação de `.epub` e `.docx` | Quire / Bookbinder Studio / InkStead | Backlog | Alto | `Pro / Full` | `app/src/main/kotlin/br/com/jotdown/ui/screens/reader/TextReader.kt` |
| 11 | `[[wikilinks]]` entre notas/fichas e páginas | InkStead | Backlog (avaliar depois) | Médio | `FOSS + Full` | `AnnotationSheet.kt`, `TextReader.kt` |
| 12 | Notas Markdown em pasta aberta + tarefas (`- [ ]`) | InkStead | Backlog (avaliar depois) | Médio | `FOSS + Full` | `TextReader.kt`, biblioteca |
| 13 | Diretriz *local-first* nas novas ferramentas de PDF/exportação | Quire / Bookbinder Studio | Backlog | Baixo (transversal) | `FOSS + Full` | Transversal |
| 14 | Busca ignorando hífens de fim de linha + corpus de testes de PDF | PDF Blood | Backlog (avaliar depois) | Baixo | `FOSS + Full` | `TextMatchUtil.kt`, `app/src/test/` |
| 15 | PoC `PdfRenderEngine` opcional via JNI (`arm64` / API 28+) | PDF Blood | Backlog (avaliar depois) | Alto | `Full` (pós-estabilização Blood p/ `FOSS`) | `app/src/full/`, camada de render do leitor |

---

*Itens 1–3 entregues na `v3.6.0`. Itens 4–7 entregues na `v3.7.0` (`year:` concluído em `v3.7.1`). Estatísticas de Leitura entregues na `v3.8.0`. Demais itens permanecem em `Backlog`.*

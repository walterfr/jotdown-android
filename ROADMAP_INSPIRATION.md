# Jotdown — Roadmap de Inspiração Externa

Registro conciso de ideias inspiradas em **Fluster**, **Quire** e **Bookbinder Studio** avaliadas para evolução do Jotdown.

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

## 3. Tabela Priorizada de Implementação

| Prioridade | Item | Origem | Status | Esforço | Flavor sugerido | Arquivos-alvo |
|---:|---|---|---|---|---|---|
| 1 | Exportação Markdown com YAML frontmatter (RAG/Obsidian/Zotero) | Fluster | Em progresso — utilitário core | Baixo–Médio | `FOSS + Full` | `app/src/main/kotlin/br/com/jotdown/util/ExportUtil.kt` |
| 2 | Mesclar/dividir PDFs por intervalo de páginas | Quire / Bookbinder Studio | Em progresso — utilitário core | Baixo–Médio | `FOSS + Full` | `app/src/main/kotlin/br/com/jotdown/util/PdfRangeMergeUtil.kt` |
| 3 | Imposição de livreto/cadernos (Folio/Quarto/Octavo + *creep*) | Quire / Bookbinder Studio | Em progresso — utilitário core | Médio | `Pro / Full` | `app/src/main/kotlin/br/com/jotdown/util/PdfBookletUtil.kt` |
| 4 | Callouts Markdown e blocos estruturados | Fluster | Backlog | Baixo | `FOSS + Full` | `app/src/main/kotlin/br/com/jotdown/ui/screens/reader/AnnotationSheet.kt` |
| 5 | Vínculos bidirecionais nota ↔ DOI/página | Fluster | Backlog | Médio | `FOSS + Full` | `AnnotationSheet.kt`, camada de dados/busca |
| 6 | Filtros facetados/estruturados na busca global | Fluster | Backlog | Médio | `FOSS + Full` | Tela de busca global / repositório |
| 7 | Utilitários em lote: escala de cinza + *auto-crop* | Quire / Bookbinder Studio | Backlog | Médio | `Pro / Full` | `PdfBookletUtil.kt` / novo helper PDF |
| 8 | Rascunho manuscrito rápido anexado ao contexto da nota | Fluster | Backlog | Médio–Alto | `Pro / Full` | `AnnotationSheet.kt`, canvas de anotação |
| 9 | Importação de `.epub` e `.docx` | Quire / Bookbinder Studio | Backlog | Alto | `Pro / Full` | `app/src/main/kotlin/br/com/jotdown/ui/screens/reader/TextReader.kt` |
| 10 | Diretriz *local-first* nas novas ferramentas de PDF/exportação | Quire / Bookbinder Studio | Backlog | Baixo (transversal) | `FOSS + Full` | Transversal |

---

*Status `Em progresso — utilitário core` indica os três utilitários prioritários atualmente em construção. Os demais itens permanecem em `Backlog`.*

# Jotdown — Release Instructions

## Version Info
- **Current version:** 3.8.1
- **Build Code:** 58
- **Last release:** December 2026 (GitHub Releases, Play Console `production`, F-Droid)
- **AAB Path:** `app/build/outputs/bundle/fullRelease/app-full-release.aab`
- **APKs Path:** `app/build/outputs/apk/{full,foss}/release/app-*.apk`

> Bump `versionCode`/`versionName` in `app/build.gradle` before every upload.

## Versioning Scheme (Pride Versioning 🏳️‍🌈 0.3.0)
From v3.1.23 onwards, the project adopts [Pride Versioning](https://pridever.org/) (`PROUD.DEFAULT.SHAME`):
- **PROUD (Major):** Bump when releasing milestone features you are really proud of (can reset the following digits, e.g. `4.0.0`).
- **DEFAULT (Minor):** Bump when making normal, expected, routine feature releases.
- **SHAME (Patch):** Bump when making hotfixes, emergency bug fixes, or corrections too embarrassing to admit.

## Recent Features (3.2.0 – 3.8.1)
- ✅ **v3.8.1:** Correções: "Páginas lidas" conta só a página em que o leitor parou, documento da lixeira fora de "Mais lidos" e TXT antigo do Windows (Windows-1252) com acentos certos
- ✅ **v3.8.0:** Estatísticas de Leitura offline (`FOSS + Full`): rastreamento automático por sessão, tempo hoje/7d/30d, páginas lidas, ritmo médio (`p/h`), sequência (*streak*), gráfico de barras, heatmap de 30 dias e ranking dos mais lidos + melhorias de usabilidade no leitor e biblioteca
- ✅ **v3.7.1:** Correções da biblioteca: pasta aberta pela aba Pasta, busca por ano (`ano:`/`year:`) e documentos ligados a pastas inexistentes
- ✅ **v3.7.0:** Perfis de ponta (Esferográfica / Tinteiro), Callouts Markdown nas fichas, link clicável de DOI, busca facetada na biblioteca (`status:`, `tag:`, `author:`, `type:`) e tooltips ao repousar caneta/mouse nas barras do leitor
- ✅ **v3.6.0:** Ferramentas PDF (extrair por intervalo, mesclar PDFs e gerar livreto/cadernos frente e verso), exportação Markdown com frontmatter YAML (Obsidian/Zotero) e melhorias de leitura, backup e lixeira
- ✅ **v3.5.2:** Backup mais rápido e confiável no Google Drive/OneDrive (streaming sem recomprimir PDFs, upload resumable e timeouts maiores) com barra de progresso em tempo real (fase, % e MB)
- ✅ **v3.5.1:** Divisão de PDFs longos com baixo consumo de memória + ajuste individual por página, tag "Para Ler", botão "Esvaziar lixeira" e correção de persistência da página/ordenação
- ✅ **v3.5.0 (Pro):** Divisão de páginas escaneadas (duas páginas por folha) com prévia do corte, rotação, ordem direita→esquerda e pular capa/páginas simples
- ✅ **v3.4.1:** Abertura direta de PDFs externos no leitor a partir de gerenciadores de arquivos (#15), suporte a múltiplos autores (ABNT/APA/BibTeX) e correções na importação CrossRef/DOI
- ✅ **v3.3.0:** Exportação de PDF vetorial editável, margens estendidas e seleção nativa de texto com destaque/sublinhado/tachado e destaques de busca
- ✅ **v3.3.0:** Borracha por traço, laço, gestos 2/3 dedos, botão lateral da caneta, tinta Bézier suave + predição stylus (`input-motionprediction`) e *One-Stroke to Shape*
- ✅ **v3.3.0:** Zoom Hi-DPI, temas Claro/Sépia/Verde/Escuro, modo livro horizontal, grid de miniaturas, inserção atômica de templates e marcadores
- ✅ **v3.3.0:** Estojo PenBox, Fita de Estudo Ativo, Multi-janela (*split-screen*), papel `ROLE_NOTES`, áudio sincronizado, bloqueio biométrico e sync WebDAV FOSS
- ✅ Formatos de citação adicionais: APA 7ª Edição e BibTeX (`.bib` export) + ISBN via Open Library API
- ✅ Busca textual completa em background no conteúdo do PDF (`PDFTextStripper`) e sumário hierárquico
- ✅ Otimização R8/ProGuard (~97% DEX) e edge-to-edge Android 15

---

## Release Process

### 1. Via GitHub Actions (Recommended)
Building via CI guarantees deterministic/reproducible builds matching F-Droid's Linux environment.

**By tag (Publishes GitHub Release with APKs and uploads AAB directly to Play Console `production`):**
```bash
git tag v3.4.0 && git push --tags
```

**By workflow dispatch (without creating tag, or for internal/beta testing or promotion):**
```bash
gh workflow run "Android Release Build" -f track=production -f status=completed
```
`track`: production | internal | alpha | beta · `status`: completed | draft

**Rebuild / Repackage tag assets:**
Workflow dispatch allows rebuilding clean APKs for an existing tag if needed for F-Droid reproducibility checks.

### 2. Local Build (Fallback)
If CI quota is exhausted or runners are unavailable, release artifacts can be built locally:
- APKs (FOSS & Full) use `jotdown-keystore.jks` (alias `key0`).
- AAB (Play Console) uses `play-upload-keystore.p12` (alias `jotdown_upload`).
- Run `./gradlew assembleFullRelease assembleFossRelease bundleFullRelease`.
- Push release to GitHub using `gh release create` and upload AAB via Google Play API script.

---

## Release Notes (3.1.8 — F0-F5 roadmap, kept for reference)

### English (en-US)
```
F0-F5 Feature Roadmap Complete!

✨ New Features:
• Reading Status Tracking: Mark documents as To Read, Reading, or Read
• Research Goals (Metas): Create folders with progress tracking and deadlines
• Atomic Notes (Fichas): Zettelkasten-style note-taking linked to document pages
• Document-Note Linking: Create notes directly from PDF pages with source tracking
• DOI Import: Auto-fill metadata from CrossRef API by entering a DOI
• Citation Infrastructure: Link highlights to source documents (foundation for knowledge graph)

🐛 Bug Fixes:
• Note deletion now waits for DB completion before closing editor (badge updates correctly)

🌍 Localization:
• Full Portuguese (PT-BR) and English (US) support
• All UI strings localized

📚 Documentation:
• New user manual: MANUAL_PT.md with complete usage guide for all features
• All features tested on Android 11+ devices

⚡ Performance:
• Offline-first architecture (zero internet required for core features)
• Autosave for notes (saves on every keystroke)
• Optimized database queries with proper indexing
```

### Portuguese (pt-BR)
```
Roadmap F0-F5 Completo! 🎉

✨ Novas Funcionalidades:
• Rastreamento de Status de Leitura: Marque documentos como Para Ler, Lendo ou Lido
• Metas de Pesquisa: Crie pastas com progresso circular e prazos
• Fichas Atômicas: Notas tipo Zettelkasten vinculadas às páginas do PDF
• Vínculo Documento-Ficha: Crie fichas direto do leitor com rastreamento de origem
• Importar DOI: Preencha metadados automaticamente via API CrossRef
• Infraestrutura de Citações: Vincule destacados a documentos fonte (base para grafo)

🐛 Correções:
• Deleção de ficha aguarda conclusão DB antes de fechar (badge atualiza corretamente)

🌍 Localização:
• Suporte completo em Português (BR) e Inglês (US)
• Todas strings da UI localizadas

📚 Documentação:
• Novo manual de usuário: MANUAL_PT.md com guia completo de uso
• Todas funcionalidades testadas em Android 11+

⚡ Performance:
• Arquitetura offline-first (zero internet necessária para funcionalidades core)
• Autosalva em fichas (salva a cada digitação)
• Queries otimizadas com índices apropriados
```

---

## Screenshots & Assets

Update these on Play Console:
- App icon: 512x512 (already up to date)
- Feature graphic: 1024x500 (update with new features)
- Screenshots: Update to show:
  1. Library with reading status filters
  2. Research goal with progress indicator
  3. PDF reader with note creation button
  4. Note editor with source document indicator
  5. Metadata sheet with DOI search field

---

## Testing Checklist

Before release:
- [ ] App opens without crashes (internal/external storage)
- [ ] Library loads all documents
- [ ] Reading status filters work (Para Ler/Lendo/Lido)
- [ ] Can create and view metas with progress
- [ ] Can create fichas and see count badge update
- [ ] Deleting ficha updates badge (bug fix)
- [ ] DOI import works (requires internet)
- [ ] Metadata saves correctly
- [ ] App languages switch (PT/EN)
- [ ] Offline functionality verified (no internet)

---

## Rollout Strategy

1. **Internal Track** (48h): Test with internal testers
2. **Staging Track** (optional): QA final pass
3. **Production Track**: Full rollout
   - Consider: 50% for 1 day → 100% if no critical issues

---

## Monitoring Post-Release

Watch for:
- Crash reports in Play Console
- User reviews mentioning bugs
- ANR (Application Not Responding) errors
- Storage permission issues on Android 13+

Check logs:
- Firebase Crashlytics (if configured)
- Play Console → Vitals → Crashes & ANRs

---

## Support

For issues or feedback:
- GitHub Issues: https://github.com/walterfr/jotdown-android/issues
- Play Console Reviews (monitor & respond)

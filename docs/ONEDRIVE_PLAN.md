# Plano: backup e sincronização no OneDrive

Status: em andamento (Fase 0 e Fase 1). Decisões aprovadas em dezembro de 2026.

## Decisões

- OneDrive só no flavor `full`, como recurso do Pro (o texto do Pro já promete o
  OneDrive). O FOSS continua com WebDAV como opção livre.
- Login com **AppAuth** (Apache 2.0), OAuth 2.0 + PKCE em Custom Tab, cliente
  público (sem segredo). Não usar MSAL: ele exige um redirect URI por chave de
  assinatura (Play App Signing e chave do GitHub/F-Droid).
- **Microsoft Graph** direto via OkHttp/Gson (já presentes pelo Retrofit). Sem
  SDK da Graph.
- Permissões em etapas: backup usa `Files.ReadWrite.AppFolder offline_access
  User.Read` (só a pasta `Apps/Jotdown`); a biblioteca (Fase 2) pede
  `Files.Read` quando for ativada.
- Upload por sessão retomável (`createUploadSession`), blocos de 10 MiB
  (múltiplo de 320 KiB). Respeitar `Retry-After` em 429/503.
- Versões anteriores: o OneDrive guarda o histórico do arquivo substituído;
  restaurar versão via `/versions`.
- Tokens e senhas criptografados com chave AES-GCM no Android Keystore.
- Authority `https://login.microsoftonline.com/common`; testar primeiro com
  contas pessoais. Contas corporativas podem exigir consentimento do admin.
- Client ID vem de `ONEDRIVE_CLIENT_ID` (propriedade Gradle ou variável de
  ambiente) e vai para `BuildConfig`. Vazio = OneDrive oculto no app.
- Redirect URI: `br.com.jotdown://oauth2redirect`.

## Fases

### Fase 0 — Preparação (corrige problemas atuais)

1. Formato único de backup: `BackupUtil` (banco + `covers/` + `pdfs/` +
   `audio/`). O Google Drive hoje monta o próprio zip sem capas e áudios.
2. `PRAGMA wal_checkpoint(FULL)` antes de copiar o banco.
3. `manifest.json` no zip (formato, versão do app, versão do banco, data,
   aparelho). Restauração recusa backup de esquema mais novo que o do app.
4. Restauração sempre em staging, inclusive para o Drive. Aceitar o layout
   antigo do zip do Drive (`backup/databases/`, `backup/pdfs/`).
5. Interface `CloudBackend` (abaixo) com Google Drive e WebDAV. O
   `BackupWorker` gera o zip uma vez e envia para todos os destinos ativos;
   WebDAV ganha backup automático.
6. `SecureStore` (Keystore) e migração da senha do WebDAV, hoje em texto puro.

### Fase 1 — Backup e restauração no OneDrive

`OneDriveAuth` (AppAuth), `OneDriveGraphClient` (upload em sessão, download,
versões), `OneDriveBackend : CloudBackend`, seção em Configurações (PT/EN),
backup automático, restaurar versão anterior.

### Fase 2 — Biblioteca do OneDrive

Navegar pastas e baixar PDF/TXT/MD (`/me/drive/items/{id}/children`, paginação
por `@odata.nextLink`), como a "Biblioteca do Drive".

### Fase 3 — Sincronização entre aparelhos (adiada)

Mesclar edições de vários aparelhos exige registrar alterações por documento e
resolver conflitos. Passo intermediário: avisar quando o backup na nuvem for mais
novo que os dados locais.

## Contratos entre os módulos

### `CloudBackend` (`app/src/main/kotlin/br/com/jotdown/data/sync/CloudBackend.kt`)

```kotlin
interface CloudBackend {
    /** Id estável: "gdrive", "webdav", "onedrive". Usado em preferências. */
    val id: String
    /** Nome exibido na interface. */
    val displayName: String
    /** Compilado neste flavor e configurado (ex.: client ID presente). */
    fun isAvailable(context: Context): Boolean
    /** Conta conectada ou credenciais preenchidas. */
    fun isConnected(context: Context): Boolean
    /** E-mail/usuário para exibir, ou null. */
    fun accountLabel(context: Context): String?
    /** Envia um zip já gerado pelo BackupUtil, substituindo o backup anterior. */
    suspend fun uploadBackup(context: Context, zip: File): Result<Unit>
    /** Baixa o backup mais recente para [dest]. Não restaura. */
    suspend fun downloadLatestBackup(context: Context, dest: File): Result<Unit>
}
```

O login de cada destino fica fora da interface (cada um tem a própria tela).

### `CloudBackends` (registro, mesmo pacote)

`object CloudBackends { fun all(context): List<CloudBackend>;
fun isAutoBackupEnabled(context, id): Boolean; fun setAutoBackupEnabled(context,
id, enabled) }`. Preferências em `jotdown_cloud_backup`. O registro junta Google
Drive, WebDAV e, se existir, OneDrive.

### `BackupUtil` (`app/src/main/kotlin/br/com/jotdown/util/BackupUtil.kt`)

- `createZipBackupFile(context): File?` — inalterado na assinatura; agora faz
  checkpoint do WAL e grava `manifest.json`.
- `restoreFromZipFileChecked(context, zip): Result<Unit>` — novo; falha com
  `BackupRestoreException(reason)` em zip inválido ou esquema mais novo. Aceita
  layout novo e o layout antigo do Drive.
- `restoreFromZipFile(context, zip): Boolean` — mantido, delega ao novo.

### `SecureStore` e `WebDavConfigStore`

- `util/SecureStore.kt`: `object SecureStore { fun putString(context, key,
  value: String?); fun getString(context, key): String? }` — AES/GCM com chave
  do Android Keystore, valores em `jotdown_secure`.
- `data/sync/WebDavConfigStore.kt`: `data class WebDavConfig(url, filename,
  username, password)`; `object WebDavConfigStore { fun load(context):
  WebDavConfig; fun save(context, config) }`. Migra a senha em texto puro de
  `jotdown_webdav` para o `SecureStore` na primeira leitura.

### Google Drive

`SyncProvider` ganha `uploadBackupFile(context, file)` e
`downloadBackupFile(context, dest)`. `backupNow`/`restoreNow` passam a usar o
`BackupUtil`. `GoogleDriveBackend` (main) envolve o `SyncProvider`.

## O que depende do mantenedor

- Registrar o app no Microsoft Entra ("Personal Microsoft accounts and any
  organizational directory", plataforma "Mobile and desktop", redirect URI
  `br.com.jotdown://oauth2redirect`) e informar o client ID.
- Atualizar Termos de Uso, "Segurança dos dados" da Play e README.
- Testar em aparelho.

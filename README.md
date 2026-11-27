# Git Folder Uploader

App Android para subir carpetas completas (con subcarpetas) a un repositorio de GitHub en un solo commit.

## Compilar
1. Sube este proyecto a un repositorio de GitHub (rama `main`). Debe incluir `.github/workflows/build.yml` y `app/debug.keystore`.
2. Ve a **Actions → Build APK** (se ejecuta con cada push, o con *Run workflow*).
3. Descarga el APK desde **Artifacts → GitFolderUploader-debug-apk**.

## Uso
1. **Iniciar sesión con GitHub**: la app muestra un código; se abre github.com/login/device, lo pegas y autorizas.
2. Elige tu repositorio de la lista, la carpeta del teléfono y pulsa **Subir carpeta**.

## Límites
- Archivos de más de 20 MB se omiten (se listan al final).
- El repositorio debe tener al menos un commit (crea un README al crearlo).
- Se omite la carpeta `.git`.

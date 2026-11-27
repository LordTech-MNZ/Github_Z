# Git Folder Uploader

App Android para subir carpetas completas (con subcarpetas) a un repositorio de GitHub en un solo commit.

## Compilar
1. Sube este proyecto a un repositorio de GitHub (rama `main`).
2. Ve a **Actions → Build APK** (se ejecuta solo con cada push, o con *Run workflow*).
3. Descarga el APK desde **Artifacts → GitFolderUploader-debug-apk**.

## Token
Crea un token en GitHub → Settings → Developer settings → Personal access tokens:
- Fine-grained: repositorio elegido, permiso **Contents: Read and write**.
- Classic: scope **repo**.

## Límites
- Archivos de más de 20 MB se omiten (se listan al final).
- El repositorio debe tener al menos un commit (crea un README al crearlo).
- Se omite la carpeta `.git`.

#!/usr/bin/env fish
set REPO_NAME "YudaKunz/ios27-control-center"
set PROJECT_DIR "/home/yuda/ios27-control-center"
set REPO_DESC "iOS 27 Liquid Glass Control Center untuk Android (diuji di Redmi Note 8 / MIUI 12) — layanan aksesibilitas ringan 60fps dengan animasi slide full-screen."

cd $PROJECT_DIR; or exit 1

if not test -f app/src/main/assets/index.html; or not test -s app/src/main/assets/index.html
    echo "[ERROR] app/src/main/assets/index.html belum ada atau masih 0 byte."
    exit 1
end

set VERSION_NAME (grep -m1 -oE 'versionName[[:space:]]*=[[:space:]]*"[^"]+"' app/build.gradle.kts | sed -E 's/.*"([^"]+)".*/\1/')
if test -z "$VERSION_NAME"
    echo "[ERROR] Gagal membaca versionName dari app/build.gradle.kts"
    exit 1
end

if test (count $argv) -gt 0
    set COMMIT_MSG $argv[1]
else
    set COMMIT_MSG "release: v$VERSION_NAME — build APK otomatis"
end

echo "[INFO] Versi terdeteksi: v$VERSION_NAME"

if not test -d .git
    git init -b main
end

git add .
if git diff --cached --quiet
    echo "[INFO] Tidak ada perubahan file baru untuk di-commit."
else
    git commit -m "$COMMIT_MSG"
end

if not git remote get-url origin >/dev/null 2>&1
    if command -q gh; and gh auth status >/dev/null 2>&1
        gh repo create $REPO_NAME --public --description "$REPO_DESC" --source=. --remote=origin --push
    else
        echo "[WARN] Login GitHub CLI dulu: gh auth login"
        exit 1
    end
else
    git push -u origin main
end

if command -q gh; and gh auth status >/dev/null 2>&1
    gh repo edit $REPO_NAME --description "$REPO_DESC" \
        --add-topic android --add-topic kotlin --add-topic webview \
        --add-topic control-center --add-topic ios27 --add-topic miui12 \
        --add-topic redmi-note-8 --add-topic accessibility-service >/dev/null 2>&1; or true

    echo "[INFO] Memantau build APK v$VERSION_NAME di GitHub Actions..."
    sleep 5
    if gh run watch --exit-status
        echo "[OK] Rilis siap di: https://github.com/$REPO_NAME/releases/tag/v$VERSION_NAME"
    else
        echo "[ERROR] Build GitHub Actions gagal. Cek log dengan: gh run view --log-failed"
        exit 1
    end
end

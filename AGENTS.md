# Aster development and release

- Work from this Git repository root. Releases use `main` tracking `origin/main` at `git@github.com:Cadalene/Aster.git`. Use the configured SSH access and Git author.
- Preserve the root `LICENSE` (GNU GPL-3.0). Use repository-relative paths or environment variables such as `ASTER_WORD_SAMPLE` in code and test scripts.
- Keep `keystore.properties`, `local.properties`, `*.jks`, `*.keystore`, `*.p12`, `*.pem`, `.env*`, `release/*.apk`, `release/*.zip`, `release/*.sha256`, and `release/*提示词*` out of commits. Never force-add signing materials, credentials, or build outputs. Check the staged changes as well as the ignore rules, since ignore rules do not apply to files already tracked.

## Publishing a new version

1. Update the code, `versionName`, and `versionCode`. Run local tests, compile the Android test APK, run lint, and build a signed Release APK. Save it as `release/Aster-vX.Y.Z-release.apk` and generate and verify its matching `.sha256` file. Keep both files local until the Release upload.
2. On `main`, run `git status -s` before committing and inspect new or changed text for credentials and hardcoded local paths as needed. Stage with `git add -A` and verify the staged changes match the release scope before running `git commit -m "Release vX.Y.Z: <简要更新说明>"` and `git push`.
3. Verify that the latest pushed `origin/main` points to the release commit. From that commit, run `git tag vX.Y.Z` and `git push origin vX.Y.Z`.
4. Create a GitHub Release using the pushed `vX.Y.Z` tag, title `Aster vX.Y.Z`, and the Latest flag. Upload only `release/Aster-vX.Y.Z-release.apk` as a manual attachment and compare its SHA-256 with the local checksum. Use the checksum file locally for verification.
   - With an installed and authenticated GitHub CLI, use `gh release create vX.Y.Z release/Aster-vX.Y.Z-release.apk --verify-tag --title "Aster vX.Y.Z" --notes-file <说明文件> --latest`.
   - Without an authenticated `gh`, finish pushing the source and tag, then hand off the web Release step with the APK path, expected SHA-256, and release notes, or use the browser tool when the user asks for it.

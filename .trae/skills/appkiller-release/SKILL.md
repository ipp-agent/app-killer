---
name: "appkiller-release"
description: "Release workflow for the AppKiller Android project: edit, commit straight to main, bump version, tag v*, watch CI, verify the signed APK on GitHub Release. Invoke whenever releasing or shipping a fix for app-killer."
---

# AppKiller Release

This skill ships changes for the self-use Android project at `/workspace`
(repo `https://github.com/ipp-agent/app-killer`). It encodes the project's
established conventions, so follow it instead of improvising.

## Project conventions (user decisions — do not deviate)

- **Small self-use project**: commit and push **directly to `main`**. Never create
  agent branches or open PRs unless the user explicitly asks.
- Release artifacts are built **only in CI**; there is no local Android SDK, so CI
  is the compile gate.
- Org-level secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
  `KEY_PASSWORD` **already exist by default** — never ask the user to configure them.
- Release signing is injected by CI via `KEYSTORE_FILE`; local builds without it
  still work unsigned.
- The sandbox may reset between turns: **always run `git log --oneline -3 && git status -sb`
  first** and re-apply uncommitted work if it was lost.

## Workflow file behaviour

`.github/workflows/build-debug.yml`:
- push to `main` → `Build debug APK` job only.
- push tag `v*` → `Build and publish release` job: decodes the keystore, runs
  `assembleRelease`, renames to `AppKiller-<tag>.apk`, creates a GitHub Release
  with generated notes. The debug job is skipped on tags.

## Release procedure

1. **Check state**
   ```bash
   cd /workspace && git log --oneline -3 && git status -sb
   ```

2. **Bump version** in `app/build.gradle.kts` (`defaultConfig`): `versionCode` +1 and
   `versionName` to the new semver. Keep the tag equal to `v` + `versionName`.

3. **Commit to main** (set the project author if unset):
   ```bash
   git config user.name "ippceo"
   git config user.email "40358735+ippceo@users.noreply.github.com"
   git add -A
   git commit -m "<type>: <summary>"
   git push origin main
   ```

4. **Tag and push**
   ```bash
   git tag -a vX.Y.Z -m "AppKiller vX.Y.Z"
   git push origin vX.Y.Z
   ```

5. **Authenticate `gh`** — it is not logged in; reuse the git credential store token:
   ```bash
   export GH_TOKEN=$(sed -n 's#https://[^:]*:\([^@]*\)@github\.com.*#\1#p' \
     /run/shared/git/credentials | head -1)
   ```

6. **Wait for the tag run** (the tag run is the newest entry):
   ```bash
   gh run list --limit 3
   gh run watch <RUN_ID> --exit-status --interval 15   # give it a 480s timeout
   ```
   Success criteria: job `Build and publish release` is `success`; `Build debug APK`
   must be `skipped`.

7. **Verify the release + asset**
   ```bash
   gh release view vX.Y.Z --json name,tagName,assets,url \
     --jq '{name,tagName,url,assets:[.assets[]|{name,size}]}'
   ```
   Expect asset `AppKiller-vX.Y.Z.apk` (~1.4 MB with R8, ~6 MB when minify is off).
   Report the release URL and APK name.

## Merging a feature branch back (only if one was used)

```bash
git checkout main && git merge --ff-only <branch> && git push origin main
git branch -d <branch> && git push origin --delete <branch>
```

## Troubleshooting

- `gh: set the GH_TOKEN` → step 5 was skipped.
- Build fails on compile → read `gh run view <RUN_ID> --log-failed`, fix, commit to
  `main`, then move the tag: `git tag -f vX.Y.Z && git push -f origin vX.Y.Z`
  (acceptable here because it is a personal project and the release is regenerated).
- Release job fails at keystore decode → check the org secrets exist; do not add new ones.
- App runtime report about Shizuku `ps` failures: commands run through a Shizuku
  **UserService** (`IUserService.aidl` + `UserService.kt` + `UserServiceClient.kt`),
  not the removed `Shizuku.newProcess`. Keep that architecture when touching shell exec.
- App crashes on launch after a release: suspect R8. Shizuku instantiates `UserService` by
  name, and R8 can fold `UserService::class.java.name` and delete the class (v2.1.0 did
  exactly this). `proguard-rules.pro` keeps all of `com.appkiller.**` — never drop that rule.
  `CrashHandler` shows the last stack trace on the next launch; ask for that screenshot
  instead of guessing, and only re-enable R8 when the built DEX still contains
  `UserService.<init>()`, `IUserService.exec` and `MainViewModel(Application)`.

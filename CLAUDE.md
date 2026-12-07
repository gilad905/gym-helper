# Gym Helper — working notes

## Always deploy after every change

After **every** change, commit and push to `main`. That is the deploy: the GitHub Actions
workflow (`.github/workflows/build.yml`) runs the core tests, builds the APK and republishes the
`latest` release that the phone installs from. Then check that the workflow run passed before
reporting the change as done; if it failed, fix it and push again.

## Layout

- `core/` — plain Kotlin (model, markdown import/export, workout runner, history). Test locally
  without the Android SDK: `gradle -p core test`.
- `app/` — Android app (Jetpack Compose). It only builds in CI (no Android SDK locally).

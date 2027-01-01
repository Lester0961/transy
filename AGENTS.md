# Transy project guide

## The development laptop is small (6 GB RAM)
- Never run `gradle`, `cargo build`, an Android emulator, Android Studio, `wrangler dev` or an AI model locally.
- Verify by pushing and reading GitHub Actions: `gh run list`, `gh run watch <id>`, `gh run view <id> --log-failed`.
- Emulator screenshots: `gh run download <id> -n screenshots -D screenshots`.
- Never clone TinyASR with its models; vendor only source, headers and licence.
- Gradle is provided by the workflow; do not add a wrapper.

## Privacy (the repository is public)
- Never commit secrets, keystores, personal recordings or real transcripts.

## Layout
- `core` pure Kotlin logic, `asr` TinyASR bridge, `app` Android app, `worker` Cloudflare Worker, `tools` scripts.

## Releasing
- Raise `versionCode` and `versionName`, add `.github/release-notes/<tag>.md`, then push the tag.
- The signing key lives outside the repository and in GitHub secrets. Never commit it or print its password.
- `gh workflow run release.yml` runs everything except publishing.

## Website
- `site/` is hosted on Vercel, project `transy-app`. The `site` workflow builds the browser recognizer; do not build it locally.
- Publish: download the `site` artifact, `vercel link --project transy-app` in it, `vercel deploy --prod`, then `gh workflow run site.yml` to test the public page.

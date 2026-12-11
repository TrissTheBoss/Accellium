# Accellium development instructions

- Read [PROMPT.md](PROMPT.md), applicable nested instructions, Git status and history, and the relevant upstream code before editing. Preserve user changes and upstream history.
- Prioritize world integrity, security, stability, compatibility and maintainability before resource usage or speed. Keep patches focused and mergeable. Reuse upstream Gradle modules, configuration, bootstrap and logging. Preserve compatibility-sensitive names and APIs.
- Follow the active milestone in [ROADMAP.md](ROADMAP.md). Verify the pinned Minecraft, loader, Java and Gradle versions from source. Use isolated worlds and legally distributable fixtures. Record commands, results, blockers and compatibility evidence. Leave failing checks visible.
- Preserve main-thread ownership, Bukkit scheduler and event semantics, mod lifecycles, authentication, permissions, and save consistency. Bound queues, pools, retries and caches. Keep configuration validated, versioned and documented.
- Profile the exact upstream baseline before proposing optimizations. Publish reproducible workload settings and raw measurements with any performance claim. Keep future GPU work optional and disabled by default, with bounded VRAM, deterministic CPU parity and CPU fallback before world mutation.
- Keep secrets out of Git, logs and public reports. Preserve GPL-3.0, upstream and dependency notices, and corresponding-source access. Review the distributable archive before release. Leave Minecraft EULA acceptance to the administrator.
- Use short-lived branches and Conventional Commits for fork changes. Review upstream merges and update provenance. Get authorization before committing, pushing, publishing, creating public repositories, or changing remote settings. Never rewrite public history or force-push without explicit authorization.
- Use least-privilege CI, pinned actions, and draft-first releases. Report actual tests, measurements, limitations and the next milestone.
- Before enabling inherited workflows in the fork, review their triggers, credentials and publication destinations. Build with the pinned wrapper and keep upstream publication tasks out of fork CI.

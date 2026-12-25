## Summary / 变更摘要

Describe what changed and why. Link the related issue or discussion when one exists. / 说明改了什么、为什么改；如有相关 issue 或讨论请附链接。

## Verification / 验证

List the commands you actually ran and what you observed. / 列出实际运行的命令与观察结果。

- [ ] `./gradlew check javadoc` (unit tests, Checkstyle, JaCoCo, API + implementation Javadoc)
- [ ] `./gradlew runGameTestServer` (when runtime behavior changes)
- [ ] Manual in-game checks are described above (when rendering, commands, or gameplay changes)

## Checklist / 检查清单

- [ ] Player-visible text uses translation keys in both Chinese and English; logs are in English.
- [ ] Public API, datapack, or config changes are reflected in the README and both changelogs.
- [ ] Breaking changes include migration notes; the network protocol version was bumped for incompatible wire changes.
- [ ] No `docs/`, `.agent-teams/`, credentials, or private design references are included.

# ModularShoot（模块化射击 / Modular Shooting）

一个基于 **NeoForge 1.21.1** 的属性驱动、模块化组装的枪械系统**框架模组**。

A **framework mod** for **NeoForge 1.21.1** — an attribute-driven, modularly-assembled gun system.

其目标是为了提供一个易于修改数值、拓展特性的射击系统。

Its goal: a shooting system where numbers are easy to tweak and features are easy to extend.

# 快速上手 / Quick Start

> 下面所有命令都需要管理员权限（权限等级 2；单人世界请在创建世界时开启作弊）。示例内容只用于演示，生存模式不会自然获得，合成表由整合包或拓展模组提供。
> Every command below requires operator permission (level 2; enable cheats in a single-player world). The example content is for demonstration only — survival players do not obtain it naturally, and recipes come from modpacks or add-on mods.

## 1. 拿到示例枪 / Get an example gun

在创造模式物品栏的 **ModularShoot** 标签页里可以直接取用，也可以执行：

```
/modularshoot gun modularshoot:blood_sword
/modularshoot gun modularshoot:composite_cane
/modularshoot gun modularshoot:peachwood_sword
```

这三把分别是血剑（近战/辅助槽，多弹丸）、复合手杖（魔法/辅助槽，带火球变体）和桃木剑（近战/魔法/枪管槽）。在创造模式物品栏里也能直接取用。

The three examples are the Blood Sword (melee/support slots, multiple pellets), the Composite Cane (magic/support slots, fireball variant) and the Peachwood Sword (melee/magic/barrel slots). They are also available in the **ModularShoot** creative tab.

## 2. 拿到插件并装上去 / Get plugins and install them

```
/modularshoot plugin modularshoot:fragment_fire
/modularshoot list plugins
```

`list plugins` 会列出全部已注册的插件 ID。打开背包或任意容器界面，把鼠标指针上的插件**右键点击**槽位里的枪即可安装；装不上时动作栏会说明原因（槽位类型不匹配、槽位已满、互斥、已安装等）。悬停查看枪的提示框可以确认它有哪些槽位。

`list plugins` lists every registered plugin ID. Open your inventory or any container screen and **right-click a gun slot while holding a plugin on the cursor** to install it. If it does not fit, the action bar explains why (no matching slot type, all slots full, mutual exclusion, already installed, ...). Hover the gun to see which slots it has.

## 3. 开火 / Shoot

主手握住枪，**按住左键**（攻击键）即可开火；打开任意界面时会暂停射击。枪不会近战攻击，也不会破坏方块。命中时准星旁会出现命中标记——白色为命中、红色为击杀、灰色为命中方块——同时播放枪械配置的命中音效。

Hold a gun in your main hand and **hold left click** (attack key) to fire; opening any screen pauses shooting. Guns never melee or break blocks. On hit a hit marker appears around the crosshair — white for a hit, red for a kill, grey for a block — and the gun's configured hit sound plays.

## 4. 动作键 / Action key

默认按 **R** 触发动作键，可在「选项 → 控制 → 按键绑定」的 ModularShoot 分类中改键。框架本身只发出动作事件；三把示例枪自带演示响应：按 R 后动作栏会显示枪名与已安装的插件数量。拓展模组可以监听 `ActionEvent` 实现自己的技能。

Press **R** by default to trigger the action key; rebind it under Options → Controls → Key Binds, in the ModularShoot category. The framework itself only fires an action event. The three example guns ship a demo response: pressing R shows the gun's name and installed plugin count on the action bar. Add-on mods can listen to `ActionEvent` to implement their own skills.

## 5. 查看、卸载与锁定插件 / Inspect, remove and lock plugins

把枪拿在主手后执行：

```
/modularshoot plugins                               # 已安装插件、实例 ID 与锁定状态
/modularshoot variants                              # 子弹变体概率
/modularshoot plugin uninstall <实例 ID>            # 卸载指定插件并返还物品
/modularshoot plugin uninstall random               # 随机卸载一个
/modularshoot plugin uninstall type <槽位类型 ID>   # 按槽位类型卸载
/modularshoot plugin uninstall all                  # 卸载全部可卸载的插件
/modularshoot plugin lock <实例 ID> true            # 锁定，防止被卸载
/modularshoot plugin lock <实例 ID> false           # 解锁
```

锁定的插件不会被任何卸载命令移除；批量卸载会逐个报告结果，没卸掉的会说明原因。

With the gun in your main hand: `/modularshoot plugins` shows installed plugins with their instance ID and lock state, and `/modularshoot variants` shows bullet variant chances. Use `plugin uninstall <instance ID|random|type <type ID>|all>` to remove plugins (items are returned to you) and `plugin lock <instance ID> <true|false>` to lock or unlock one. Locked plugins are never removed by any uninstall command; batch uninstall reports every plugin individually and explains why any could not be removed.

## 6. 命令一览 / Command overview

所有命令都在 `/modularshoot` 下，需要权限等级 2。按 Tab 可以补全子命令以及已注册的枪械、插件和槽位类型 ID。

All commands live under `/modularshoot` and require permission level 2. Press Tab to complete subcommands and registered gun, plugin and slot type IDs.

| 命令 / Command | 作用 / Purpose |
| --- | --- |
| `help`（或直接输入 `/modularshoot`） | 显示命令帮助 / show command help |
| `list guns` | 列出已注册的枪械及名称 / list registered guns with their names |
| `list plugins` | 列出已注册的插件及名称，并标出主手枪上已安装、已锁定的插件 / list registered plugins; marks the ones installed on and locked in the held gun |
| `gun <枪械 ID>` | 给自己一把枪 / give yourself a gun |
| `plugin <插件 ID> [数量]` | 给自己插件 / give yourself plugins |
| `plugin uninstall <实例 ID\|random\|type <类型 ID>\|all>` | 卸载主手枪上的插件并返还物品 / remove plugins from the held gun and return the items |
| `plugin lock <实例 ID> <true\|false>` | 锁定或解锁插件 / lock or unlock an installed plugin |
| `plugins` | 主手枪上已安装的插件 / installed plugins on the held gun |
| `variants` | 子弹变体概率 / bullet variant chances |
| `stats` | 主手枪的最终属性 / resolved stats of the held gun |
| `bullets` | 当前维度的活跃子弹 / active bullets in this dimension |
| `debug` | 开关调试信息 / toggle debug output |
| `validate` | 校验数据包 / validate the loaded datapacks |

## 7. 配置 / Configuration

- 客户端配置 `config/modularshoot-client.toml`：子弹贴近镜头时的半透明淡出等纯客户端表现。
- 通用配置 `config/modularshoot-common.toml`：子弹同步的距离分档与间隔、每维度与每玩家活跃子弹上限、子弹最长存活时间、动作键最小间隔、严格数据校验。这些值以服务端为准，修改后即时生效，无需重启。
- 游戏内也可以从「模组 → ModularShoot → 配置」打开带本地化标题和说明的配置界面。

- Client config `config/modularshoot-client.toml`: client-only visuals such as the near-camera translucency fade of bullets.
- Common config `config/modularshoot-common.toml`: bullet sync distance bands and intervals, active bullet limits per dimension and per player, maximum bullet lifetime, action key cooldown and strict datapack validation. These values are server-authoritative and take effect immediately without a restart.
- In game, open **Mods → ModularShoot → Config** for a config screen with localized titles and tooltips.

## 8. 小提示 / Good to know

- 枪只能拿在主手：放进副手会被自动退回背包（背包满则换到空的主手，再不行才掉在脚边），并在动作栏提示。
- 示例数据包含 3 把枪、17 个插件、4 种槽位类型。随时可以用 `/modularshoot validate` 检查数据包是否有错。
- Guns only work in the main hand: a gun put in the offhand is moved back to your inventory (or an empty main hand, and only dropped as a last resort) with an action-bar notice.
- The example datapack ships 3 guns, 17 plugins and 4 slot types. Run `/modularshoot validate` at any time to check the datapack for errors.

# 特色 / Features

## 属性驱动 / Attribute-Driven

枪械属性要求绑定到原版的属性系统里的属性，这使玩家/装备的属性修饰符可以影响到枪械。  
这意味着你只需要给玩家打上原版的属性修饰符，就可以让枪械数值增加，或是增添特性，这使增强枪械的饰品和装备的开发变得非常简单。

Gun stats must be bound to vanilla attributes, so player/equipment attribute modifiers affect guns directly.  
Just apply a vanilla attribute modifier to a player and their gun gets stronger — or gains traits. Building gun-boosting trinkets and gear becomes trivial.

## 数据驱动 / Data-Driven

大部分注册工作由数据包完成，随时reload，随时体验。

Most registrations are done through data packs — reload anytime and feel it immediately.

## 夺舍 / Body Snatching

可以将现有的物品（原版的、或是其它模组的）加冕为本模组的插件或枪械，只是附加了枪械/插件的功能，不会动原有的id，以及其原有的功能（如合成表、饰品栏槽位等）。

You can crown an existing item (vanilla, or from another mod) as one of our plugins or guns. It only tacks on gun/plugin functionality — the original id and its features (crafting recipes, trinket slots, etc.) stay untouched.

## 模块化插件系统 / Modular Plugin System

你玩过神化或者挖矿与砍杀这两个模组吗？他们都有把宝珠嵌到装备里的玩法。我们也做了，把插件嵌到枪械里。  
不同的是，我们的孔分类型，而且想注册多少个就有多少个，插件可以同时支持多种孔——说白了就是基于tag匹配的插孔。  
并且我们还提供了互斥和优先级等功能。

Ever played Apotheosis or Mine & Slash? They both let you socket orbs into gear. We did the same — socket plugins into guns.  
The twist: our sockets are typed and infinitely registrable, and a plugin can fit multiple socket types — tag-matching sockets, basically.  
We also ship mutual-exclusion groups and priorities.

## 动态渲染 / Dynamic Rendering

我们抄袭了以撒的结合，枪械纹理、子弹支持动态调色、纹理的叠加以及其它的视觉效果，叠加源可以是插件、也可以是饰品。

We shamelessly copied The Binding of Isaac — gun textures and bullets support dynamic tinting, texture layering and other visual effects, stacking from plugins or even trinkets.

## 开放的拓展点 / Open Extension Points

我们添加了很多钩子、很多事件。

We added a ton of hooks and a ton of events.

## 一些开发便利和约定 / Dev Conveniences & Conventions

对于一些常见的拓展玩法，我们提供了统一的接口和系统。  
例如枪械动作键 ，子弹变体权重池（为了做概率发射子弹变体），以及更多。   
_（但没有换弹系统）_

For common extension patterns, we provide unified interfaces and systems.  
E.g. a gun action key, a weighted bullet-variant pool (for random variant fire), and more.  
_(But no reload system.)_

## 有缺点 / The Downsides

枪械不支持3D模型，如果Minecraft是个2D游戏就没有这个缺点了；（不过子弹是支持3D模型的！）    
视觉方面难以惊艳所有人，实际上我只关心好不好玩，哈哈。

Guns don't support 3D models — if Minecraft were a 2D game, this downside wouldn't exist at all. (Bullets, though, do support 3D models!)  
The visuals won't wow everyone; honestly, I only care whether it's fun. Haha.

# 安装与集成 / Installation & Integration

## 环境要求 / Requirements

- Minecraft **1.21.1**、NeoForge **21.1.233 或更高版本**、Java **21**。
- 0.4.0 包含破坏性 API 与数据包变更，网络协议为 **5**；0.3.x 与 0.4.0 的客户端和服务端必须同时升级。旧版附属模组需按 [更新记录](CHANGELOG.md) 的迁移说明适配。

- Minecraft **1.21.1**, NeoForge **21.1.233 or newer**, and Java **21**.
- 0.4.0 has breaking API and datapack changes and uses network protocol **5**. 0.3.x and 0.4.0 clients and servers must upgrade together. Older add-ons need the migration notes in the [changelog](CHANGELOG_EN.md).

## 玩家安装 / For players

从发布页下载 `modularshoot-0.4.0.jar`（不要选 `-sources` 或 `-javadoc`），放入 NeoForge 1.21.1 服务端或客户端的 `mods/` 目录。也可以从源码构建：

Download `modularshoot-0.4.0.jar` from the release page (not the `-sources` or `-javadoc` jar) and place it in the `mods/` directory of a NeoForge 1.21.1 server or client. Or build from source:

```bash
./gradlew build
# 主模组 JAR / the mod jar: build/libs/modularshoot-0.4.0.jar
```

## Maven 坐标 / Coordinates

```text
org.yanbwe.modularshoot:modularshoot:0.4.0
```

发布的构件包括模组 JAR、`-sources.jar`（含公共 API 与实现源码）、`-javadoc.jar`（含公共 API 与实现的文档）、POM 与校验和。`publishToMavenLocal`、`publish` 与 GitHub Packages 发布都会生成校验和附属文件。JAR 本身已包含公共 API，不需要再额外添加 API 依赖。版本号的唯一来源是 `gradle.properties` 中的 `mod_version`；本地构建可用 `-Pmod_version=…` 临时覆盖，无需改动文件，但正式发布只接受与 `mod_version` 完全一致的 `vX.Y.Z` 标签。

Published artifacts are the mod JAR, `-sources.jar` (public API and implementation sources), `-javadoc.jar` (public API and implementation documentation), the POM, and checksums. `publishToMavenLocal`, `publish`, and GitHub Packages publication all produce checksum sidecar files. The JAR already bundles the public API, so no separate API dependency is needed. The single source of the version is `mod_version` in `gradle.properties`. A local build may override it temporarily with `-Pmod_version=…` without editing files; official releases accept only a `vX.Y.Z` tag that exactly matches `mod_version`.

## 本地发布与使用 / Publish and consume locally

本地发布不需要令牌：

Local publication needs no token:

```bash
./gradlew publishToMavenLocal   # ~/.m2/repository/org/yanbwe/modularshoot/modularshoot/0.4.0/
./gradlew publish               # 本项目下被忽略的 repo/ 目录 / ignored repo/ directory in this project
```

在 NeoForge 模组项目中添加仓库与依赖：

Add the repository and dependency to your NeoForge mod project:

```groovy
repositories {
    mavenLocal()
}
dependencies {
    implementation "org.yanbwe.modularshoot:modularshoot:0.4.0"
}
```

## GitHub Packages

GitHub Packages 的 Maven 仓库即使对公开包也要求认证。发布时提供 GitHub 用户名与具有 `write:packages` 权限的令牌，消费时令牌至少具有 `read:packages` 权限。Gradle 属性 `gpr.user`、`gpr.key` 可写在用户目录的 `gradle.properties` 中；未设置时分别回退到环境变量 `GITHUB_ACTOR`、`GITHUB_TOKEN`。两组凭据都提供后才会启用发布仓库，本地发布不会尝试访问网络。

The GitHub Packages Maven registry requires authentication even for public packages. For publishing, provide a GitHub username and a token with `write:packages`; for consuming, the token needs at least `read:packages`. Set the Gradle properties `gpr.user` and `gpr.key` in your user-level `gradle.properties`, or omit them to fall back to the environment variables `GITHUB_ACTOR` and `GITHUB_TOKEN`. The publishing repository is enabled only when both credentials are available, so local publication never attempts network access.

```bash
./gradlew publish -Pgpr.user=<github-user> -Pgpr.key=<token>
```

消费方仓库配置（坐标仍为 `org.yanbwe.modularshoot:modularshoot:0.4.0`）：

Consumer repository setup (coordinates are still `org.yanbwe.modularshoot:modularshoot:0.4.0`):

```groovy
repositories {
    maven {
        name = "GitHubPackages"
        url = uri("https://maven.pkg.github.com/Yanbwe/ModularShoot")
        credentials {
            username = providers.gradleProperty("gpr.user").orElse(providers.environmentVariable("GITHUB_ACTOR")).getOrNull()
            password = providers.gradleProperty("gpr.key").orElse(providers.environmentVariable("GITHUB_TOKEN")).getOrNull()
        }
    }
}
```

上游发布流程只在推送与版本一致的 `vX.Y.Z` 标签时运行：先校验标签、`mod_version` 与中英文更新记录一致，再从该标签重新构建并发布，不会改写仓库中的版本号。

The upstream publishing workflow runs only for a pushed `vX.Y.Z` tag matching the project version: it verifies that the tag, `mod_version`, and both changelogs agree, then rebuilds from that tag and publishes without rewriting the version in the repository.

# 文档库 / Documentation

[Yanbwe's WIKI](https://yanbwe.github.io/Yanbwe-Wiki/modularshoot/)

# 常见问题 / FAQ

**Q1**：你为什么要做这个模组？  
**A1**：本来只是Yanbwe给自己的模组包用的，但是考虑到设计很有意思，就做成人人都可以用的模组，希望开发者都能在开发数值膨胀的射击内容时保持幸福。

**Q1**: Why did you make this mod?  
**A1**: It started as a private mod for Yanbwe's own modpack, but the design turned out interesting enough to release as a framework anyone can use. May every developer stay happy while crafting their number-bloated shooting content.

**Q2**：会支持更多Minecraft版本吗？例如1.20.1？  
**A2**：无计划，我在等Minecraft的最新版本出现质变的那一天。

**Q2**: Will you support more Minecraft versions, like 1.20.1?  
**A2**: No plans. I'm waiting for the day the latest Minecraft version has a qualitative breakthrough.

**Q3**：模组的封面跟模组有什么关系？  
**A3**：这是我梦到的。

**Q3**: What does the mod's cover art have to do with the mod?  
**A3**: I dreamed it.

**Q4**：等等，我只是个玩家，这个模组有可以玩的东西吗？
**A4**：有三把看起来跟枪有关系的物品和十七个自称插件的物品——我的意思是，有一些示例内容。然后你可以期待一下Yanbwe后面开发的拓展模组。

**Q4**: Wait, I'm just a player — does this mod have anything to play with?  
**A4**: There are three items that look gun-related and seventeen items that call themselves plugins — I mean, some sample content. And stay tuned for Yanbwe's upcoming expansion mods.

**Q5**：我以为这是打枪的，结果示例内容让我觉得这是个奇异古怪的模组。
**A5**：发挥你的想象力，“射击”可不是枪械的特权。

**Q5**: I thought this was about shooting guns, but the sample content makes me think this is a weird, quirky mod.  
**A5**: Use your imagination — "shooting" isn't exclusively a gun thing.

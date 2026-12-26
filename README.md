# CatArmor

3D armor for Paper and Folia servers, made straight from Blockbench. Players without mods see it, and clients that cannot show 3D get flat armor instead of nothing.

![A player in full 3D armor with horns, antlers and a glowing belt, without a shader pack](docs/images/armor.jpg)

*Without a shader pack. The armor in these pictures is an example and does not come with CatArmor.*

**Status: early.** One jar for Paper and Folia, 1.21.6 to 26.3. Clients from 1.21.6 to 26.3 see 3D. Clients on 1.21.4 and 1.21.5, and newer than 26.3, get the flat armor.

## Use

1. Put `CatArmor.jar` into `plugins` and start the server.
2. Put your `.bbmodel` files into `plugins/CatArmor/models`. The file name becomes the set id: `a-z 0-9 _ -`.
3. Run `/catarmor reload`.
4. Run `/catarmor give <player> <set>`.

If a model breaks later, `/catarmor reload` says why and players keep the last version that worked, also after a restart. CatArmor saves that version in `plugins/CatArmor/last-working`. To remove a set, delete its file from `models` and reload.

The pack goes into Nexo, ItemsAdder and CraftEngine by itself. If you host your pack some other way, take `plugins/CatArmor/pack.zip`.

| Command | |
|---|---|
| `/catarmor give <player> <set> [piece]` | Gives the armor |
| `/catarmor check <player>` | Says why this player may not see 3D armor, and whether the finished pack is fine |
| `/catarmor reload` | Reads the models again and lets the pack plugins rebuild |

All of them need `catarmor.admin`.

### Use the armor in other plugins

Any plugin that can set item components works:

- `item_model`: `catarmor:<set>_<piece>`
- `equippable`: slot, and for chestplate, leggings and boots `asset_id: catarmor:<set>_<piece>`. Leave `asset_id` out for the helmet.

[docs/example.md](docs/example.md) (Vietnamese) shows how to move a pack made for MythicArmors to CatArmor, with ItemsAdder or Nexo.

## Model rules

- Top level groups: `head body waist left_arm right_arm left_leg right_leg left_boot right_boot`. Leave out what you do not need.
- Only cubes. The helmet becomes an item model, so its cubes may turn around one axis by at most 45 degrees.
- Groups and cubes with Export turned off in Blockbench are left out.
- A texture with the same name plus `_e` glows.
- Animated textures are strips with the frames below each other. Set the frame time in Blockbench.
- Textures ending in `_layer_1` and `_layer_2` (64x32) are used as the flat armor. Without them CatArmor draws the flat armor from the model.
- Textures ending in `_chestplate`, `_leggings`, `_boots` are used as item icons. Without them CatArmor draws the icons.

## One pack plugin per server

Let only one of Nexo, ItemsAdder and CraftEngine send the pack. In our test all three ran on one server and only the pack of CraftEngine reached the client: ItemsAdder answered 404 as long as CraftEngine was installed. `/catarmor check` warns about this, because the server only remembers the answer to the last pack.

Nexo 1.19.1 cannot deliver any pack with `Pack.server.type: SELFHOST`, with or without CatArmor. Use another type there.

## ItemsAdder

ItemsAdder ships its own armor shader, which replaces the one of CatArmor. Set this in `plugins/ItemsAdder/config.yml` and run `/iazip`:

```yaml
resource-pack:
  zip:
    custom_armors_shaders_legacy:
      vanilla:
        generate_shader:
          1_21_5_plus: false
```

ItemsAdder armor made the old way, with colored leather, needs that shader and will look like plain leather.

## CraftEngine

CraftEngine 26.10 builds its pack on a reload, not when the server starts. After you update CatArmor or change models while the server is off, run `/catarmor reload`. Until then players get the old pack.

Its pack is made for the version of the server and newer. If older clients join your server through ViaVersion, set the oldest one in `plugins/CraftEngine/config.yml` and run `/catarmor reload`. Otherwise clients from 1.21.6 to 1.21.8 refuse the whole pack of a 1.21.11 server and see no body armor:

```yaml
resource-pack:
  supported-version:
    min: "1.21.6"
```

## Client mod (optional)

Shader packs such as those for Iris replace every shader of the game, so no resource pack can show 3D armor under them. For players who want both there is a small mod for Fabric and NeoForge. It reads the armor out of the same resource pack and draws it as real models: with shadows under a shader pack, with the enchantment glint, and without the cost of the armor shader. The server needs nothing extra, and players without the mod see what they saw before.

| ![The same 3D armor in fog under a shader pack](docs/images/shader-pack-1.jpg) | ![The same 3D armor at sunrise under a shader pack, with shading and a glowing belt](docs/images/shader-pack-2.jpg) |
|---|---|

*With a shader pack and the client mod.*

Take the jar for your loader and Minecraft version:

| Minecraft | Fabric | NeoForge |
|---|---|---|
| 1.21.9, 1.21.10 | `CatArmor-Fabric-1.21.9-1.21.10` | `CatArmor-NeoForge-1.21.9-1.21.10` |
| 1.21.11 | `CatArmor-Fabric-1.21.11` | `CatArmor-NeoForge-1.21.11` |
| 26.1, 26.1.1, 26.1.2 | `CatArmor-Fabric-26.1-26.1.2` | `CatArmor-NeoForge-26.1-26.1.2` |
| 26.2 | `CatArmor-Fabric-26.2` | `CatArmor-NeoForge-26.2` |
| 26.3 | `CatArmor-Fabric-26.3` | `CatArmor-NeoForge-26.3` |

On Fabric it needs Fabric Loader 0.17 (0.18.4 from 26.1 on), but no Fabric API. NeoForge itself only has beta versions for 1.21.9, 26.1 and 26.1.1. There is no mod for 1.21.6 to 1.21.8.

## Who sees what

| Player | Sees |
|---|---|
| Java 1.21.6 to 26.3 | 3D armor |
| Java 1.21.9 to 26.3 with the client mod, shader pack or not | 3D armor |
| Java 1.21.4 and 1.21.5, and newer than 26.3 | flat armor, 3D helmet |
| Java with a shader pack (Iris), without the mod | flat armor, 3D helmet |
| Refused the pack, or it failed to load | no body armor |
| Bedrock | not supported yet |

**Weak devices:** Options > Accessibility > Glint Strength at 0% switches a player to flat armor, which costs nothing.

## Limits

- Without the client mod, the enchantment glint does not show on 3D armor, and armor on entities scaled above normal size may be cut off at the edges.
- Armor trims do not show on 3D armor when the client mod draws it.
- From 26.1 on, baby mobs show only the helmet: the game gave them a body of their own shape, with its own armor textures. Players are not affected.
- 26.2 with the graphics API set to Vulkan (experimental, not the default) shows the flat armor without the client mod. So does 26.2 or newer on an OpenGL driver without `GL_ARB_shader_draw_parameters`.
- With the client mod and a shader pack, glowing parts are drawn at full brightness; they do not give off light.
- Another resource pack that changes `assets/minecraft/shaders/core/entity` turns 3D off. `/catarmor check` finds this when that pack is merged into yours.

## How it works

The model is stored inside the armor texture. The shader turns two faces of each vanilla limb into a cover on the screen and traces the cubes for every pixel. It needs only GLSL 330 and no GPU extension. See [docs/FORMAT.md](docs/FORMAT.md).

## Build

`mvn package`, with Java 21. It compiles against the oldest supported Paper API; `mvn test -Dpaper.version=26.3.build.278-stable -Dmaven.compiler.release=25` (Java 25) checks the newest. `tools/shader-test` compares the shader with the original model in a browser; it needs the files of `assets/minecraft/shaders/include` from your own client in `tools/shader-test/vanilla`.

The client mod is in `mod` and builds with Gradle 9.8 and Java 25 (and 21 for the versions before 26.1). `gradle build` puts all jars into `mod/build/jars`. The sources are written for 1.21.11; `mod/build.gradle` lists the few names that differ in the other versions, and `gradle.properties` in each version folder lists the Minecraft versions its jars accept.

This starts a real client with the finished jar, dresses it and takes every picture twice, by the shader and by the mod:

```
gradle :26.1:runFabric -Pmc=26.1.2 -Ppack=<pack.zip of the plugin>
gradle :neoforge:runClient -Pmc=26.1.2 -Ppack=<pack.zip of the plugin>
python compare.py build/run/fabric-26.1.2/screenshots
```

Add `-Pmods=<folder with Iris and Sodium> -Pshaderpack=<file.zip>` for a shader pack, `-Pbackend=vulkan` for Vulkan (from 26.2 on, on NeoForge from 26.3 on), `-Pwithout` to leave CatArmor out and see vanilla armor as the game draws it, and `-Pout=<name>` to keep the pictures of several runs.

## License

MIT

The files in the folders of `src/main/resources/shaders` replace `core/entity` of Minecraft, one folder for each group of versions. They come from the game and belong to Mojang, except for the few lines that mention CatArmor. `armor.vsh` and `armor.fsh` next to them are the shader of CatArmor; the plugin puts them into each of those files.

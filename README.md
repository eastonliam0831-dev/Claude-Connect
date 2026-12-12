# Claude Hands (client-side Fabric mod)

Let Claude play Minecraft for you. Client only, works on any server that allows automation. Mod Menu: click the mod's config button. Keys: K = open menu, J = emergency stop.

## Build
1. Go to https://fabricmc.net/develop, pick your Minecraft version, and note the Fabric API + Loader + Loom versions.
2. Put them in gradle.properties (fabric_api_version, modmenu_version, minecraft_version, loom_version).
3. Needs JDK 25. Run: ./gradlew build   (generate the wrapper with `gradle wrapper` if you don't have one, or copy gradlew + gradle/ from the Fabric template)
4. Jar is in build/libs/. Drop it in mods/ with Fabric API and Mod Menu.

## Use
Settings tab -> paste Anthropic API key -> Save. Chat tab: give goals. Actions tab: click any of 1000+ actions (no AI used, free).

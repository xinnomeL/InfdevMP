# Building and releasing

Use PowerShell 7, Python 3.10+, and JDK 21 or later. Run these commands from the repository root. `project.json` lists the sibling repositories needed for this checkout. Keep their checkout folder names as listed there. `python tools/prepare.py` stages the shared source from those checkouts and prepares Maven libraries. Edit shared files in their own checkout, then rerun preparation before rebuilding. Use the same dependency commits for repeatable releases. For an individual Alpha or Infdev port, append `--game <build>` to download and remap the original client listed in its Prism profile. Downloads come from the launcher profile and Ornithe. Keep those files in the local build directories.

## Build entry points

| Project | Client and server |
| --- | --- |
| IndevMP | `./work/indev-coop/build.ps1 -GameVersion 20100223 -Release <version> -Destination ./outputs` |
| InfdevMP | Run `work/infdev-mp/build-client.ps1` and `build-server.ps1` with `-GameVersion inf-20100630-1835 -Release <version> -Destination ./outputs`. |
| AlphaMP | Run the same two InfdevMP scripts with `-Rewrite -GameVersion a1.2.6 -Release <version> -Destination ./outputs`. |
| PCMP | Use the matching `work/pcmp/build-*.ps1`. For RubyDung, run `build-ruby-server.ps1` and `build-ruby-client.ps1 -Version rd-132211`. |
| ClassicMP | `work/classic-mp/build-client.ps1` compiles the shared client. The shared server uses the PCMP RubyDung server build as its base and the selected version's profile. |
| STMP | `./work/stmp/build.ps1` compiles the shared backend and the original Survival Test adapters. |

Pass `-JdkBin (Split-Path (Get-Command javac).Source)` when a script defaults to a specific JDK installation. For Classic, Survival Test and early PCMP, the original client and matching mappings may need to be placed at the paths listed in the version's build script. The scripts that assemble historical Classic/PCMP releases also use earlier release configurations as staging inputs. The checked-in `profiles/` files record those configurations as editable text.

For ClassicMP, use `python tools/profile-jar.py <build> client <release> <compiled-client.jar> <output.jar>` to select the matching client profile. For the shared server, run `work/pcmp/build-ruby-server.ps1` and use `work/pcmp/build/staging-rd-160052/pcmp-server-rd-160052.jar` as the base with the same command and `server` in place of `client`. Edit the shared server in IndevMP and Classic's world adapter in PCMP.

## GitHub Releases

Build and test the client and server for the exact game version, then package its Prism instance. For profiles supported by the generic packager, run `python tools/prism.py <build> <client.jar> <destination.zip> --legacyfix <legacyfix.jar>`. Use the original project packager where a profile needs an extra bootstrap or mapping file. When bundling LegacyFix, use the project packager to preserve its notices and accompanying source.

Create a GitHub release for the mod version and attach the project's client mod JAR, dedicated server JAR, and Prism ZIP for each supported game build. Use distinct filenames with the game version and client/server role. Include the matching original game build in the release notes so server operators can provide that JAR locally. Commit the source and text profiles. Keep original Minecraft binaries, saves, and server or launcher state out of Git and release assets.

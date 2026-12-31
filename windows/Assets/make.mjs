import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL("../../", import.meta.url));
const source = "design/CrossBat.png";
const convert = (...args) => execFileSync("magick", [source, ...args], { cwd: root });
for (const [name, size] of Object.entries({ Small: 44, Tile: 150, Store: 50 }))
  convert("-resize", String(size), "windows/Assets/" + name + ".png");
convert("-define", "icon:auto-resize=256,128,64,48,32,24,16", "windows/Assets/CrossBat.ico");
convert("-trim", "+repage", "-bordercolor", "none", "-border", "8", "-define", "icon:auto-resize=256,128,64,48,32,24,20,16", "windows/Assets/Tray.ico");

#!/usr/bin/env node
/** Godot 截图：Xvfb + Mesa llvmpipe 真实渲染，--write-movie 输出 PNG 帧序列。
 *
 *  node scripts/godot-shot.mjs [--out DIR] [--frames 90] [--fps 12] [--wheel-in 14]
 *
 *  --wheel-in N 用 xdotool 向窗口发 N 次滚轮上滚，可截到缩放过程。
 *  需要 Xvfb :99（Xvfb :99 -screen 0 1280x720x24）、xdotool 与 Godot X11 依赖：
 *    xvfb xdotool libfontconfig1 libxcursor1 libwayland-client0 libxi6 libgl1-mesa-dri
 *  ensure-universe.mjs 的 guard 会在 /usr/bin/Xvfb 存在时自动拉起 :99。
 */
import { spawn, execFileSync } from 'node:child_process';
import fs from 'node:fs';

import path from 'node:path';
import { fileURLToPath } from 'node:url';
const REPO_ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const GODOT = process.env.GODOT_BIN || '/root/workspace/.godot-bin/Godot_v4.3-stable_linux.arm64';
const args = process.argv.slice(2);
const get = (name, def) => {
    const i = args.indexOf(name);
    return i >= 0 ? args[i + 1] : def;
};
const PROJECT = path.resolve(REPO_ROOT, get('--project', 'godot/cogito'));
const out = get('--out', '/root/workspace/shots');
const frames = get('--frames', '90');
const fps = get('--fps', '12');
const wheel = parseInt(get('--wheel-in', '0'), 10);
const wheelOut = parseInt(get('--wheel-out', '0'), 10);
const keys = get('--key', '').split(',').filter(Boolean);
const drag = get('--drag', '').split(',').map(Number);
const godotArgs = get('--godot-args', '').split(' ').filter(Boolean);
const click = get('--click', '').split(',').map(Number);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const env = { ...process.env, DISPLAY: ':99' };

if (!fs.existsSync('/tmp/.X11-unix/X99')) {
    console.error('Xvfb :99 未运行：Xvfb :99 -screen 0 1280x720x24 -nolisten tcp'
        + '（缺包时装 xvfb xdotool libfontconfig1 libxcursor1 libwayland-client0 libxi6）');
    process.exit(1);
}
fs.mkdirSync(out, { recursive: true });
for (const f of fs.readdirSync(out)) {
    if (/^frame\d+\.png$/.test(f)) fs.unlinkSync(`${out}/${f}`);
}

const spawnArgs = [
    '--display-driver', 'x11', '--rendering-driver', 'opengl3',
    '--rendering-method', 'gl_compatibility', '--path', PROJECT,
    '--resolution', '1280x720', '--fixed-fps', fps,
    '--write-movie', `${out}/frame.png`, '--quit-after', frames,
];
if (godotArgs.length) spawnArgs.push('--', ...godotArgs);
const godot = spawn(GODOT, spawnArgs, { env, stdio: ['ignore', 'pipe', 'pipe'] });
let log = '';
godot.stdout.on('data', (d) => log += d);
godot.stderr.on('data', (d) => log += d);

if (wheel > 0 || wheelOut > 0 || keys.length || drag.length === 4 || click.length === 2) {
    let win = '';
    for (let i = 0; i < 80; i++) {
        try {
            win = execFileSync('xdotool', ['search', '--onlyvisible', '--name', 'Universe|Wandering'], { env })
                .toString().trim().split('\n')[0];
        } catch { /* 窗口还没出现 */ }
        if (win) break;
        await sleep(250);
    }
    if (!win) console.error('未找到 Godot 窗口，跳过模拟输入');
    else {
        execFileSync('xdotool', ['mousemove', '640', '360'], { env });
        for (const k of keys) {
            execFileSync('xdotool', ['key', k], { env });
            await sleep(200);
        }
        if (drag.length === 4) {
            execFileSync('xdotool', ['mousemove', String(drag[0]), String(drag[1])], { env });
            execFileSync('xdotool', ['mousedown', '1'], { env });
            execFileSync('xdotool', ['mousemove', String(drag[2]), String(drag[3])], { env });
            // Give Godot a frame to process the motion BEFORE the button-up,
            // otherwise the drag is swallowed.
            await sleep(300);
            execFileSync('xdotool', ['mouseup', '1'], { env });
            await sleep(500);
        }
        if (click.length === 2) {
            execFileSync('xdotool', ['mousemove', String(click[0]), String(click[1])], { env });
            execFileSync('xdotool', ['click', '1'], { env });
            await sleep(300);
        }
        if (wheel > 0) {
            execFileSync('xdotool', ['click', '--repeat', String(wheel), '--delay', '25', '4'], { env });
        }
        if (wheelOut > 0) {
            execFileSync('xdotool', ['click', '--repeat', String(wheelOut), '--delay', '25', '5'], { env });
        }
    }
}

await new Promise((r) => godot.on('exit', r));
const shots = fs.readdirSync(out).filter((f) => /^frame\d+\.png$/.test(f)).sort();
console.log(log.split('\n').filter((l) => /landing|Movie|Done|ERROR|SCRIPT|megastructure-/.test(l)).join('\n'));
console.log(`frames=${shots.length} last=${out}/${shots.at(-1)}`);

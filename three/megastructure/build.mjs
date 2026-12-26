#!/usr/bin/env node
/** 部署时准备巨构的第三人称角色资产，写进 three-watch 的部署目录。
 *
 *  用法：node build.mjs <输出目录>（由 scripts/three-watch.mjs 传入）
 *
 *  与 three/long-wind/build.mjs、unsung-vale/build.mjs 一样的「二进制不入库」策略：
 *  CC0 的 VRM 角色与 VRMA 动作片段在部署时从上游取到 gitignored 的 dl/megastructure/，
 *  由 scripts/stage-megastructure-walker.mjs 重定向、裁剪、保留 VRM/MToon 材质参数后
 *  合成 walker.glb 放进部署目录；仓库里既没有源素材也没有合成后的 walker.glb。
 *  native.pck 里的 boot.gd 仍只热重载 megastructure.gd，脚本运行时用 GLTFDocument
 *  HTTP 拉同目录的 walker.glb 解析，按 MToon 参数重建赛璐璐渲染链并跑动画状态机；
 *  拉不到则退回程序化人形，离线照样能玩。
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { ensureWalkerSources, readWalkerVrm, readWalkerClips, buildWalker } from '../../scripts/stage-megastructure-walker.mjs';

const ROOT = path.dirname(fileURLToPath(import.meta.url));
const OUT = path.resolve(process.argv[2] || ROOT);
const DST = path.join(OUT, 'walker.glb');

// 拉不到上游素材时不能让整轮部署失败：__build 不 bump 会连热重载一起停掉。
// 少了 walker.glb 只是回落程序化人形，游戏照常可玩。
try {
    await ensureWalkerSources();
} catch (e) {
    console.error('megastructure: 跳过角色资产（回退程序化人形）', String(e).slice(0, 200));
    process.exit(0);
}
const out = buildWalker(readWalkerVrm(), readWalkerClips());
let same = false;
try { same = fs.readFileSync(DST).equals(out); } catch {}
if (same) {
    console.log(`megastructure: walker.glb up to date (${out.length}B)`);
} else {
    fs.mkdirSync(OUT, { recursive: true });
    fs.writeFileSync(DST, out);
    console.log(`megastructure: deployed walker.glb ${out.length}B -> ${DST}`);
}

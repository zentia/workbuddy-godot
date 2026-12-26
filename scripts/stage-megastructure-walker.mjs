#!/usr/bin/env node
/** 给 three/megastructure/ 准备第三人称角色：CC0 二游 VRM + CC0 VRMA 动作 → walker.glb。
 *
 *    node scripts/stage-megastructure-walker.mjs [输出路径]
 *
 *  资产在部署时从上游取、不进仓库（dl/ 与 three/megastructure/walker.glb 均 gitignore）：
 *  - 模型 pink_vtuber_vrm0.vrm：H0541yomi/pink-vtuber「Pink Claw-Clip Girl」VRM 0.x，
 *    README 与内嵌 meta.licenseName 都是 CC0（明确 redistribute / no credit needed）。
 *    VRoid Studio 建模 + Blender 收尾，樱粉半扎发 + 抓夹、青色眼睛、白色羽绒外套、
 *    米色开衫、黑色短裙；26,310,724B，1.627m 高、63,498 tris、8 蒙皮 / 511 骨骼
 *    （头发与裙摆弹簧骨链）、27 组 MToon 材质、83 组表情 / 1265 个 morph target。
 *    相比之前 VRoid 2018 官方样例 Sendagaya_Shino（31k tris / 17 材质 / 校服平涂），
 *    几何密度翻倍且是设计过的角色造型，不是默认预设。
 *  - 动画 idle-01 / walk / run-slow：VRMA 1.0，SanHsien/voxavatar 的
 *    public/assets/manifest.json 逐条标注 CC0 1.0（sashii「Sachi VRMA 1」、
 *    sashii 重定向自 JenJell 的 Josie 动作），sha256 与清单核对。
 *
 *  VRMA 是 VRM 1.0 的「归一化人形骨架」动画；VRM 0.x 是 −z 朝前的 VRoid 骨架
 *  （所有节点本地旋转都是单位四元数）。按 pixiv/three-vrm 的
 *  createVRMAnimationHumanoidTracks / createVRMAnimationClip 做重定向：
 *    · 旋转四元数 180° Y 翻转 (x,y,z,w)→(−x,y,−z,w)
 *    · hips 位移翻 x/z、y 不变，整体乘 humanoidY / restHipsPosition.y
 *    · 通道目标按 VRMC_vrm_animation.humanoid.humanBones 映射到 VRM 的 humanoid 节点
 *  表情/视线通道、VRM 扩展、法线/缩略图、41 组 morph target 全部丢掉，但**保留
 *  VRM/MToon 的完整材质参数**（_ShadeColor / _ShadeShift / _ShadeToony /
 *  _OutlineWidth / _OutlineColor / _IndirectLightIntensity / _BlendMode …），以及
 *  MToon 的 _SphereAdd 球面边缘光与 _EmissionMap 头发高光贴图，写进
 *  asset.extras.wb_mtoon 与额外贴图槽。这些正是二游角色的赛璐璐渲染链路，
 *  不能像早先那样退化成 KHR_materials_unlit 平涂。
 *  megastructure.gd 运行时读这份表，把 GLTFDocument 生成的 StandardMaterial3D
 *  换成 MToon 风格 spatial shader + 反面外扩描边 pass。26MB → 约 10MB 单文件 GLB，
 *  内含 idle / walk / run 三段动画。
 *
 *  pck 仍然只有 GDScript；这份 GLB 由 three/megastructure/build.mjs 部署到游戏目录，
 *  megastructure.gd 用 HTTPRequest + GLTFDocument 加载并按实测速度跑动画状态机，
 *  拉不到就回落程序化人形。
 */
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const DL = path.join(ROOT, 'dl/megastructure');
const DST = path.join(ROOT, 'three/megastructure/walker.glb');
const VRM_FILE = path.join(DL, 'pink_vtuber_vrm0.vrm');
const ANIM_DIR = path.join(DL, 'anims');
const CLIPS = [
    { name: 'idle', file: 'idle-01.vrma', repo: 'SanHsien/voxavatar', gitPath: 'public/assets/animations/idle-01.vrma', sha256: '5ed6c016df035b21daaefe64751e1356387c6a33693d31366b0912ac7566ea92' },
    { name: 'walk', file: 'walk.vrma', repo: 'SanHsien/voxavatar', gitPath: 'public/assets/animations/walk.vrma', sha256: '51c4158488a86a6bb99b978fb4d269e1798f9749bceaf0420473bae413fc3271' },
    { name: 'run', file: 'run-slow.vrma', repo: 'SanHsien/voxavatar', gitPath: 'public/assets/animations/run-slow.vrma', sha256: '54fff21bbbbbe6364dc812f39dd849eadb61de3888b556580143d386592d17e5' },
];
const VRM_REPO = 'H0541yomi/pink-vtuber';
const VRM_GIT_PATH = 'out/pink_vtuber_vrm0.vrm';
const VRM_SIZE = 26310724;
const VRM_SHA256 = 'aa849a42442325b93c75878b91658b1e2ef41bcfe739fb1fae3e9b7d5216a808';

function sha256(buf) { return crypto.createHash('sha256').update(buf).digest('hex'); }

/** 走 api.github.com 的 contents / git blob 接口取二进制（raw.githubusercontent 在本环境很慢）。 */
async function fetchGithub(repo, gitPath) {
    const headers = { 'User-Agent': 'workbuddy-godot', Accept: 'application/vnd.github+json' };
    try {
        const tok = fs.readFileSync(path.join(ROOT, '.github-token'), 'utf8').trim();
        if (tok) headers.Authorization = 'Bearer ' + tok;
    } catch {}
    const r = await fetch(`https://api.github.com/repos/${repo}/contents/${gitPath}`,
        { headers, signal: AbortSignal.timeout(60000) });
    if (!r.ok) throw new Error(`${repo}/${gitPath} contents HTTP ${r.status}`);
    const j = await r.json();
    if (j.content) return Buffer.from(j.content, 'base64');
    const b = await fetch(`https://api.github.com/repos/${repo}/git/blobs/${j.sha}`,
        { headers, signal: AbortSignal.timeout(180000) });
    if (!b.ok) throw new Error(`${repo}/${gitPath} blob HTTP ${b.status}`);
    return Buffer.from((await b.json()).content, 'base64');
}

/** 缺什么补什么，并核对 VRMA 的 CC0 清单 sha256。 */
export async function ensureWalkerSources() {
    fs.mkdirSync(ANIM_DIR, { recursive: true });
    if (!fs.existsSync(VRM_FILE) || sha256(fs.readFileSync(VRM_FILE)) !== VRM_SHA256) {
        const b = await fetchGithub(VRM_REPO, VRM_GIT_PATH);
        if (b.length !== VRM_SIZE || sha256(b) !== VRM_SHA256)
            throw new Error('VRM sha256 与 CC0 清单不符 ' + b.length);
        fs.writeFileSync(VRM_FILE, b);
        console.log('megastructure: fetched CC0 pink_vtuber_vrm0.vrm', b.length + 'B');
    }
    for (const c of CLIPS) {
        const p = path.join(ANIM_DIR, c.file);
        if (fs.existsSync(p) && sha256(fs.readFileSync(p)) === c.sha256) continue;
        const b = await fetchGithub(c.repo, c.gitPath);
        if (sha256(b) !== c.sha256) throw new Error('VRMA sha256 与 CC0 清单不符: ' + c.file);
        fs.writeFileSync(p, b);
        console.log('megastructure: fetched CC0 VRMA', c.file, b.length + 'B');
    }
}

export function readWalkerVrm() { return fs.readFileSync(VRM_FILE); }
export function readWalkerClips() {
    return CLIPS.map(c => ({ name: c.name, buf: fs.readFileSync(path.join(ANIM_DIR, c.file)) }));
}

function parseGlb(buf) {
    if (buf.toString('utf8', 0, 4) !== 'glTF') throw new Error('不是 GLB');
    const jsonLen = buf.readUInt32LE(12);
    const json = JSON.parse(buf.toString('utf8', 20, 20 + jsonLen));
    const bo = 20 + jsonLen + 8;
    const bin = buf.subarray(bo, bo + buf.readUInt32LE(20 + jsonLen));
    return { json, bin };
}

/** 从 glTF accessor 读出数值数组（只支持这里用到的 FLOAT / SCALAR / VEC3 / VEC4）。 */
function readAccessor(g, accIdx) {
    const a = g.json.accessors[accIdx];
    const bv = g.json.bufferViews[a.bufferView];
    const off = (bv.byteOffset || 0) + (a.byteOffset || 0);
    const n = { SCALAR: 1, VEC2: 2, VEC3: 3, VEC4: 4 }[a.type];
    const stride = bv.byteStride || n * 4;
    const out = [];
    for (let i = 0; i < a.count; i++) {
        const v = [];
        for (let k = 0; k < n; k++) v.push(g.bin.readFloatLE(off + i * stride + k * 4));
        out.push(v);
    }
    return { type: a.type, n, values: out };
}

// ---- 极简四元数 / 骨架世界变换（VRMA 通道是「归一化 T-pose 骨架的绝对局部旋转」，
//      必须先换成世界空间增量旋转，才能贴到 VRM 0.x 的原始骨骼上，见下） ----
function qMul(a, b) {
    return [
        a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
        a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
        a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
        a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2],
    ];
}
function qInv(q) { return [-q[0], -q[1], -q[2], q[3]]; }
function qRot(q, v) {
    const [x, y, z, w] = q;
    const tx = 2 * (y * v[2] - z * v[1]), ty = 2 * (z * v[0] - x * v[2]), tz = 2 * (x * v[1] - y * v[0]);
    return [v[0] + w * tx + y * tz - z * ty, v[1] + w * ty + z * tx - x * tz, v[2] + w * tz + x * ty - y * tx];
}
const Q0 = [0, 0, 0, 1];
/** glTF 节点的世界旋转/位移（上游资产 scale 均为 1，已在构建前核对）。 */
function worldTransforms(j) {
    const parent = new Array(j.nodes.length).fill(-1);
    for (let i = 0; i < j.nodes.length; i++) for (const c of j.nodes[i].children || []) parent[c] = i;
    const cache = new Map();
    function wt(i) {
        if (cache.has(i)) return cache.get(i);
        const n = j.nodes[i], p = parent[i];
        const base = p >= 0 ? wt(p) : { wr: Q0, wp: [0, 0, 0] };
        const wr = qMul(base.wr, n.rotation || Q0);
        const r = qRot(base.wr, n.translation || [0, 0, 0]);
        const o = { wr, wp: [base.wp[0] + r[0], base.wp[1] + r[1], base.wp[2] + r[2]] };
        cache.set(i, o);
        return o;
    }
    for (let i = 0; i < j.nodes.length; i++) wt(i);
    return { wr: j.nodes.map((_, i) => cache.get(i).wr), wp: j.nodes.map((_, i) => cache.get(i).wp), parent };
}
/** 最近的人形骨骼祖先节点；找不到（hips）就用 hips 的直接父节点——与 three-vrm 的 hipsParent 一致。 */
function parentBoneNode(wt, boneSet, node, hipsNode) {
    let p = wt.parent[node];
    while (p >= 0 && !boneSet.has(p)) p = wt.parent[p];
    return p >= 0 ? p : wt.parent[hipsNode];
}

function writeGlb(json, bin) {
    let js = Buffer.from(JSON.stringify(json), 'utf8');
    const jpad = (4 - (js.length % 4)) % 4;
    if (jpad) js = Buffer.concat([js, Buffer.alloc(jpad, 0x20)]);
    const res = Buffer.alloc(12 + 8 + js.length + 8 + bin.length);
    res.write('glTF', 0); res.writeUInt32LE(2, 4); res.writeUInt32LE(res.length, 8);
    res.writeUInt32LE(js.length, 12); res.writeUInt32LE(0x4E4F534A, 16); js.copy(res, 20);
    const bo = 20 + js.length;
    res.writeUInt32LE(bin.length, bo); res.writeUInt32LE(0x004E4942, bo + 4); bin.copy(res, bo + 8);
    return res;
}

/** 纯函数：VRM + VRMA 片段 → 单个可给 Godot GLTFDocument 解析的 GLB。
 *  索引约定：keepAcc/addAccessor 一律返回最终 accessors 数组下标，
 *  keepBV 一律返回最终 bufferViews 数组下标，不存在二次压缩重映射。 */
export function buildWalker(vrmBuf, clips) {
    const g = parseGlb(vrmBuf);
    const j = g.json;
    const humanBones = {};
    for (const b of j.extensions.VRM.humanoid.humanBones) humanBones[b.bone] = b.node;
    const hipsNode = j.nodes[humanBones.hips];
    const vrmHipsY = hipsNode.translation[1];

    const chunks = [];
    const bvMap = new Map();
    const accMap = new Map();
    const newBVs = [];
    const newAcc = [];
    let off = 0;
    function pushBV(bytes, v) {
        const nv = { buffer: 0, byteOffset: off, byteLength: bytes.length };
        if (v && v.byteStride !== undefined) nv.byteStride = v.byteStride;
        if (v && v.target !== undefined) nv.target = v.target;
        const k = newBVs.push(nv) - 1;
        chunks.push(bytes); off += bytes.length;
        const pad = (4 - (off % 4)) % 4;
        if (pad) { chunks.push(Buffer.alloc(pad)); off += pad; }
        return k;
    }
    function keepBV(i) {
        if (bvMap.has(i)) return bvMap.get(i);
        const v = j.bufferViews[i];
        const k = pushBV(g.bin.subarray(v.byteOffset || 0, (v.byteOffset || 0) + v.byteLength), v);
        bvMap.set(i, k);
        return k;
    }
    function keepAcc(i) {
        if (accMap.has(i)) return accMap.get(i);
        const a = { ...j.accessors[i] };
        if (a.bufferView !== undefined) a.bufferView = keepBV(a.bufferView);
        const k = newAcc.push(a) - 1;
        accMap.set(i, k);
        return k;
    }
    function addAccessor(vals, type, n) {
        const b = Buffer.alloc(vals.length * n * 4);
        vals.forEach((v, i) => v.forEach((x, k) => b.writeFloatLE(x, (i * n + k) * 4)));
        const a = { bufferView: pushBV(b), componentType: 5126, count: vals.length, type };
        if (vals.length) {
            a.min = Array.from({ length: n }, (_, k) => Math.min(...vals.map(v => v[k])));
            a.max = Array.from({ length: n }, (_, k) => Math.max(...vals.map(v => v[k])));
        }
        return newAcc.push(a) - 1;
    }

    // 1) 几何：节点 / 属性 / 索引 / 蒙皮逆绑定矩阵。morph target 与 weights 全丢（表情用不到）。
    const outNodes = j.nodes.map(n => {
        const o = { ...n };
        delete o.weights; delete o.extensions;
        return o;
    });
    const outMeshes = j.meshes.map(m => ({ name: m.name, primitives: m.primitives.map(p => {
        const q = { mode: p.mode === undefined ? 4 : p.mode, material: p.material,
            attributes: Object.fromEntries(Object.entries(p.attributes).map(([k, v]) => [k, keepAcc(v)])) };
        if (p.indices !== undefined) q.indices = keepAcc(p.indices);
        return q;
    }) }));
    const outSkins = j.skins.map(s => {
        const o = { ...s };
        if (o.inverseBindMatrices !== undefined) o.inverseBindMatrices = keepAcc(o.inverseBindMatrices);
        return o;
    });

    // 2) 材质：basecolor + MToon 附加贴图（matcap 边缘光、头发高光、脸部描边宽度）。
    //    早先这里写 KHR_materials_unlit 并按贴图均值改 baseColorFactor，等于把
    //    VRM/MToon 的赛璐璐光照整条丢掉，还把眼线/睫毛的深红 baseColorFactor 冲掉：
    //    人物变成一张不吃光的亮纸片，正是「原生二游渲染链路」缺失的地方。
    //    现在保留原始 baseColorFactor，材质走标准 PBR 描述，GLTFDocument 会生成
    //    StandardMaterial3D；megastructure.gd 运行时按 wb_mtoon 换成 MToon 风格 shader。
    const texMap = new Map(), imgMap = new Map();
    const outTex = [], outImg = [];
    function keepTex(i) {
        if (texMap.has(i)) return texMap.get(i);
        const t = { ...j.textures[i] };
        const ii = t.source;
        if (!imgMap.has(ii)) {
            const im = { ...j.images[ii] };
            im.bufferView = keepBV(im.bufferView);
            imgMap.set(ii, outImg.push(im) - 1);
        }
        t.source = imgMap.get(ii);
        return texMap.set(i, outTex.push(t) - 1).get(i);
    }
    const outMat = j.materials.map(m => {
        const out = { name: m.name, pbrMetallicRoughness: { ...(m.pbrMetallicRoughness || {}) } };
        delete out.pbrMetallicRoughness.metallicRoughnessTexture;
        out.pbrMetallicRoughness.metallicFactor = 0.0;
        out.pbrMetallicRoughness.roughnessFactor = 0.9;
        if (m.doubleSided !== undefined) out.doubleSided = m.doubleSided;
        if (m.alphaMode !== undefined) out.alphaMode = m.alphaMode;
        if (m.alphaCutoff !== undefined) out.alphaCutoff = m.alphaCutoff;
        if (out.pbrMetallicRoughness.baseColorTexture)
            out.pbrMetallicRoughness.baseColorTexture = { ...out.pbrMetallicRoughness.baseColorTexture,
                index: keepTex(out.pbrMetallicRoughness.baseColorTexture.index) };
        // 法线图必须进 GLB：GLTFDocument 会给蒙皮网格生成 TANGENT/BINORMAL，
        // 卡通渲染的 shade 分级和头发高光要靠它把赛璐璐色阶贴到发丝/衣料起伏上。
        // 8×8 的 Shader_NoneNormal 占位图跳过。
        if (m.normalTexture && realTex(m.normalTexture.index))
            out.normalTexture = { ...m.normalTexture, index: keepTex(m.normalTexture.index) };
        return out;
    });

    // VRM 0.x materialProperties 与 glTF materials 同序；textureProperties 的槽位
    // 就是 glTF textures 下标。_SphereAdd 是 MToon 的球面加法边缘光（VRoid 导出叫
    // Matcap_Rim / Matcap_RimHair，Blender 收尾的自制模型叫 MatcapWarp），
    // 头发的 _EmissionMap 就是高光图（VRoid 导出为 *_spe）。
    // 8×8 的 Shader_NoneBlack / MatcapWarp 是导出器补位的黑图，必须跳过，
    // 否则把它们当真 matcap 挂进 shader 会把边缘光整条乘成 0。
    const mp = j.extensions.VRM.materialProperties;
    const rimOf = new Map(), speOf = new Map(), owtOf = new Map();
    function realTex(i) {
        if (i === undefined || !j.textures[i]) return false;
        const im = j.images[j.textures[i].source];
        if (!im || im.bufferView === undefined) return false;
        return j.bufferViews[im.bufferView].byteLength >= 1024;
    }
    for (let mi = 0; mi < mp.length; mi++) {
        const tp = mp[mi].textureProperties || {};
        if (realTex(tp._SphereAdd)) rimOf.set(mi, keepTex(tp._SphereAdd));
        // 脸部描边宽度图（256²，逐 UV 控制描边粗细，MToon 的 _OutlineWidthTexture）。
        if (realTex(tp._OutlineWidthTexture)) owtOf.set(mi, keepTex(tp._OutlineWidthTexture));
        if (/HAIR/.test(j.materials[mi].name)) {
            let spe = tp._EmissionMap;
            if (!realTex(spe)) spe = j.textures.findIndex(t => j.images[t.source].name.endsWith('_spe'));
            if (realTex(spe)) speOf.set(mi, keepTex(spe));
        }
    }
    // 参数表写进 asset.extras：Godot 的 GLTFState.get_json() 能原样读出，
    // get_images()/get_textures() 能按下面这些槽位取回贴图，不需要猜材质名。
    const wb_mtoon = j.materials.map((m, mi) => {
        const f = mp[mi].floatProperties || {}, v = mp[mi].vectorProperties || {};
        return {
            n: m.name,
            sh: (v._ShadeColor || [1, 1, 1, 1]).slice(0, 3),
            ss: f._ShadeShift ?? -0.6, st: f._ShadeToony ?? 0,
            sg: f._ShadingGradeRate ?? 1,
            ii: f._IndirectLightIntensity ?? 0.1,
            ow: f._OutlineWidth ?? 0, oc: (v._OutlineColor || [0, 0, 0, 1]).slice(0, 3),
            co: f._Cutoff ?? 0.5,
            // MToon 的参数化边缘光：VRoid 导出把 _SphereAdd 当 matcap，Blender 收尾的
            // 自制模型只有 8×8 黑占位图，改用 _RimColor / _RimLift / _RimFresnelPower。
            rc: (v._RimColor || [0, 0, 0, 1]).slice(0, 3),
            rl: f._RimLift ?? 0, rp: Math.min(64, f._RimFresnelPower ?? 4),
            am: m.alphaMode === 'BLEND' ? 2 : (m.alphaMode === 'MASK' ? 1 : 0),
            ds: m.doubleSided ? 1 : 0,
            rim: rimOf.has(mi) ? rimOf.get(mi) : -1,
            spe: speOf.has(mi) ? speOf.get(mi) : -1,
            owt: owtOf.has(mi) ? owtOf.get(mi) : -1,
            // 金属/硬质配件走窄高光，软布料不吃镜面；二游角色的扣件、拉链、发夹
            // 靠这一档把材质层次拉开，而不是全场同一个 Blinn-Phong。
            mt: /Zipper|Teeth|Snaps|Buttons|ClawClip|Choker/.test(m.name) ? 1 : 0,
            hair: /HAIR/.test(m.name) ? 1 : 0,
            eye: /EYE|FACE/.test(m.name) ? 1 : 0,
        };
    });

    // 3) 动画：VRMA 的 humanoid 通道按骨骼名重定向到 VRM 节点。
    //    VRMA 通道的值是「归一化 T-pose 骨架上节点的绝对局部旋转」，不能直接用：
    //    three-vrm 的 VRMAnimationLoaderPlugin 先换算成世界空间增量旋转
    //      a' = p * a * w^-1   (p = 父人形骨骼世界旋转, w = 该骨骼世界静止旋转)
    //    createVRMAnimationHumanoidTracks 再对 VRM 0.x 做 180° Y 翻转；
    //    VRMHumanoidRig.update() 最后贴回原始骨架：raw = P^-1 * rig * P * restQ。
    const vrmWt = worldTransforms(j);
    const parsed = clips.map(c => {
        const v = parseGlb(c.buf);
        const hb = v.json.extensions.VRMC_vrm_animation.humanoid.humanBones;
        const rev = new Map();
        for (const [bone, o] of Object.entries(hb)) rev.set(o.node, bone);
        const wt = worldTransforms(v.json);
        const boneSet = new Set(Object.values(hb).map(o => o.node));
        return { name: c.name, v, hb, rev, wt, boneSet, hipsNode: hb.hips.node,
            a: v.json.animations[0] };
    });
    // 所有会被动画驱动的骨骼，用于给 idle 补齐静止姿态轨（否则切 idle 时腿停在走路最后一帧）
    const allBones = new Set();
    for (const p of parsed) for (const c of p.a.channels) {
        const bone = p.rev.get(c.target.node);
        if (bone !== undefined && humanBones[bone] !== undefined) allBones.add(bone);
    }
    const outAnims = [];
    for (const p of parsed) {
        const restHipsY = p.wt.wp[p.hipsNode][1];
        const scale = vrmHipsY / restHipsY;
        const hp = p.wt.parent[p.hipsNode];
        const hipsParentWr = hp >= 0 ? p.wt.wr[hp] : Q0;
        const hipsParentWp = hp >= 0 ? p.wt.wp[hp] : [0, 0, 0];
        const chans = [], samplers = [];
        const driven = new Set();
        let duration = 0;
        for (const c of p.a.channels) {
            const bone = p.rev.get(c.target.node);
            if (bone === undefined || humanBones[bone] === undefined) continue;  // 表情 / 未映射骨骼
            const s = p.a.samplers[c.sampler];
            const times = readAccessor(p.v, s.input);
            const vals = readAccessor(p.v, s.output);
            let conv;
            if (c.target.path === 'rotation') {
                const pn = parentBoneNode(p.wt, p.boneSet, c.target.node, p.hipsNode);
                const P = pn >= 0 ? p.wt.wr[pn] : Q0;
                const W = p.wt.wr[c.target.node];
                const vn = humanBones[bone];
                const vpn = vrmWt.parent[vn];
                const Pv = vpn >= 0 ? vrmWt.wr[vpn] : Q0;
                const restQv = j.nodes[vn].rotation || Q0;
                conv = vals.values.map(q => {
                    const rig = qMul(qMul(P, q), qInv(W));             // 世界空间增量
                    const flipped = [-rig[0], rig[1], -rig[2], rig[3]]; // VRM 0.x 绕 Y 180°
                    return qMul(qMul(qMul(qInv(Pv), flipped), Pv), restQv);
                });
            } else if (c.target.path === 'translation') {
                // VRMAnimationLoaderPlugin 先按 hipsParent 世界矩阵变换；再翻 x/z 并乘
                // humanoidY / restHipsPosition.y（three-vrm createVRMAnimationHumanoidTracks）
                conv = vals.values.map(t => {
                    const r = qRot(hipsParentWr, t);
                    const w = [hipsParentWp[0] + r[0], hipsParentWp[1] + r[1], hipsParentWp[2] + r[2]];
                    return [-w[0] * scale, w[1] * scale, -w[2] * scale];
                });
            } else continue;
            duration = Math.max(duration, times.values.at(-1)?.[0] || 0);
            const inAcc = addAccessor(times.values, times.type, times.n);
            const outAcc = addAccessor(conv, vals.type, vals.n);
            samplers.push({ input: inAcc, output: outAcc, interpolation: s.interpolation || 'LINEAR' });
            chans.push({ sampler: samplers.length - 1, target: { node: humanBones[bone], path: c.target.path } });
            driven.add(bone);
        }
        if (p.name === 'idle') {
            // idle 的 CC0 片段只有头/颈/上臂 4 条轨；其余骨骼补两帧静止姿态，
            // 让 walk/run → idle 的交叉淡入把全身拉回绑定姿态，而不是卡在最后一帧。
            const dur = duration || 1;
            const tAcc = addAccessor([[0], [dur * 0.5], [dur]], 'SCALAR', 1);
            for (const bone of allBones) {
                if (driven.has(bone)) continue;
                const isHips = bone === 'hips';
                const vn = humanBones[bone];
                const base = isHips ? (j.nodes[vn].translation || [0, 0, 0]).slice()
                                   : (j.nodes[vn].rotation || Q0).slice();
                // 极小幅摆动（<0.12°），避免 GLTF 导入器把「恒等于绑定姿态」的轨整条优化掉；
                // 有这些轨，walk/run → idle 的交叉淡入才能把腿、脊柱、手指拉回静止姿态。
                const bump = base.slice();
                if (isHips) bump[1] += 0.0005; else bump[0] += 0.002;
                const acc = addAccessor([base, bump, base], isHips ? 'VEC3' : 'VEC4', isHips ? 3 : 4);
                samplers.push({ input: tAcc, output: acc, interpolation: 'LINEAR' });
                chans.push({ sampler: samplers.length - 1,
                    target: { node: humanBones[bone], path: isHips ? 'translation' : 'rotation' } });
            }
        }
        outAnims.push({ name: p.name, channels: chans, samplers });
    }

    const out = {
        asset: { ...j.asset, generator: 'workbuddy-godot CC0 VRM+VRMA+MToon stage',
            extras: { wb_mtoon, wb_materials: outMat.map(m => m.name) } },
        scene: j.scene, scenes: j.scenes, nodes: outNodes,
        meshes: outMeshes, skins: outSkins, materials: outMat,
        textures: outTex, images: outImg, samplers: j.samplers,
        accessors: newAcc, bufferViews: newBVs, buffers: [{ byteLength: off }],
        animations: outAnims,
    };
    return writeGlb(out, Buffer.concat(chunks));
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    await ensureWalkerSources();
    const buf = buildWalker(readWalkerVrm(), readWalkerClips());
    const dst = process.argv[2] || DST;
    fs.writeFileSync(dst, buf);
    console.log('->', dst, buf.length + 'B', 'clips', CLIPS.map(c => c.name).join(','));
}

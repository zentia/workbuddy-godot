# 巨构 · 绝对尺度

**原创场景**，不复制任何具体作品、角色、画面或资产。视觉规则取自「巨构」/「巨大沉默物体」
（Big Dumb Object）/ 砼核 / 梦核这一类美学本身：

> 超尺度混凝土巨物 × 1.8m 的尺度标尺 × 云海荒原 = 尺度震撼；
> 不讲故事、刻意留白、文明离场后的空旷；把混凝土、高架、体育场、墙、塔这些熟悉元素
> 的尺度关系全部改变，让建筑变成地貌；赭金逆光 × 青蓝阴影的低饱和冷暖对冲 +
> 强侧光/逆光 + 超广角 + 缓慢推进。

本工程把这套规则写成**程序化几何 + 第三人称漫游**，而不是 AI 出图：所有体块、窗格、柱列、
巨环与云板都在 `native/megastructure.gd` 里由确定性随机生成，纹理、光照图、立面阴影图也全是
运行时生成的。`native.pck` 只有 46KB 且只含 GDScript；第三人称角色是部署目录里单独的一份
`walker.glb`（CC0 二游 VRM + CC0 VRMA 动作合成，运行时 HTTP 拉取 + `GLTFDocument` 解析），
**不进 pck、也不进仓库**，拉不到就退回程序化人形。

## 复用与技术

沿用 `three/walking-block/native/` 的原生复刻骨架：`_mat()` / `_item()` / `_emit()`
（一个 `MultiMesh` 承载全部实例，顶点色着色；建筑叠世界坐标三平面 shader，
全场再叠两张运行时烘焙的世界空间光照图：XZ 天空/太阳可见度 + 正交立面阴影）、
`POST_GLSL` 的 `hint_screen_texture`
全屏后期（体积暖光晕、逆光光束、暗角、颗粒、色差、片头片尾 fade 与 letterbox）、
`ProceduralSkyMaterial` + 指数/高度雾 + glow + ACES、`_eval_shot()` 电影分镜，
以及 MMO 式第三人称操控（左下摇杆 + 右侧拖动转视角）、第三人称/电影镜头切换的触摸与鼠标交互。

* **主巨构**：900×430×170m，7 段分区，中段高两端低（读作「山」而不是「楼」）；
  每段有退台冠部、18 根竖向肋、每 26m 一道凹廊横带、22 列窗格矩阵
  （绝大多数是暗洞，约 1.5% 还亮着暖窗）、伸缩缝；底部裙房与扶壁把它压进荒原。
* **巨环**：半径 980m、环心在画面外的上半段弧，72 段切线体块 + 内侧细肋。
* **无限墙**：2600m 长墙 + 72 根柱列 + 每隔 6 根一盏极小柱顶灯，也是尺度标尺。
* **第三人称 / 尺度标尺**：一个 1.8m 的带骨架人物（从 14, 0, 42 出发）既是玩家
  也是尺度标尺，旁边一辆 4.2m 的车留在原地。角色不再和建筑共用一个 `MultiMesh`，
  主用 `walker.glb` 的 511 骨骼 VRM 角色（63,498 tris / 27 组 MToon 材质）+
  `idle`/`walk`/`run` 动画状态机，离线回落
  `Node3D` 关节层级 + 低分段原语网格（详见「角色模型」一节）；
  `_pose_figure()` 每帧把 `figure_root` 贴到 `figure_pos`、绕 Y 转到 `face_yaw`
  （移动方向，与相机 `yaw` 分离），并调 `_sync_char_anim()` 按实测速度切状态、
  对齐步频、暂停时冻结姿态。
  `_step_player()` 把左摇杆向量按相机 `yaw` 拆成
  `fwd`/`right`，以 `WALK_SPEED=1.6` m/s（每秒不到一个身高，推满摇杆可加速到
  `RUN_NOMINAL=2.9` m/s）驱动小人前后左右极慢移动，
  限制在 ±2400m 荒原内；小人的暖色光晕 `figure_halo` 跟着走。
  不推摇杆时保持 `face_yaw` 方向的**极慢自动漫游**（尺度标尺不能站死），
  动作越平静，巨物越显得巨大。
* **荒原云海**：6000×6000 地面 + `CLOUD_BANDS` 三层云带共约 800 个 lobe。
  远带（z −2800…−1500）低而密、顶点色趋近地平线色，被指数雾吃成连续云海地平线；
  中带（−1500…−480）是主要团絮体积；近带（260…1400）稀疏大团做前景遮挡。
  每朵云由 3–5 个重叠 lobe 组成：沿圆周错开、各自缩放与绕 Y 轴小角度旋转，
  消除硬边矩形；中心 lobe 更厚更高，按高度与向阳方向（`+x` 侧光）提亮并偏暖，
  背光边缘更冷更暗。`z ∈ (−480, 260)` 与巨构底面足迹留空，免得云板穿过混凝土
  或糊住贴地机位。全部靠顶点色着色、不做透明排序，云底由高度雾与荒原连成一片。
  `_emit()` 返回的 `MultiMesh` 交给 `_pose_clouds()` 每帧改写变换，用 `t` 做
  周期数百秒的极慢漂移（x 14m / z 9m / y 2.2m，相位按 lobe 随机），
  比 64s 的镜头推进慢一个量级，才显得巨大而近乎静止。
* **色彩**：不做鲜艳彩色，靠**色相分离**建立巨构感。`ZENITH` / `GROUND_COL` /
  `HEMI_SKY` 压向冷青钢灰（天顶、荒原、环境补光、阴影），`HORIZON` / `MIST` /
  `FOG_COLOR` / `CONCRETE` / `KEY_COLOR` 推向赭金琥珀（地平线、云海、大气雾、裸混凝土、
  强侧光）；巨环顶点色从冷灰渐变到暖赭，暖窗、柱顶灯、光束与逆光光晕统一偏琥珀。
  `adjustment_saturation=0.94` / `contrast=1.06` 保持低饱和，`ambient_light_energy=0.95`
  给足环境补光，避免冷阴影糊成死黑。
* **三段式色彩分级**：`POST_GLSL` 的 `u_shadow_tint` / `u_high_tint` 按
  `dot(col, luminance)` 加权，给暗部补冷青、亮部补赭金，进一步拉开冷暖对冲而不改明度结构；
  逆光光束 `u_shaftcol` 与 `_post()` 的主光晕也改成琥珀色，冷色只保留巨构顶部的小灯。
  于是 `f_void` 是冷天顶 → 赭金地平线，`f_low` / `f_wall` 是青蓝钢灰的阴影巨物，
  分镜之间色温本身也在对冲。
* **光**：单盏强侧光 `DirectionalLight3D`（能量 1.55、近场 90m 级联阴影）+ 冷青半球环境光。
* **逆光光束**：`_update_halos()` 把逆光光源 `(820, 300, -1500)` 投影到屏幕，写入
  `u_sun` / `u_shafts`；`POST_GLSL` 沿 uv→光源方向做 12 步径向遮挡采样
  （`smoothstep(0.10,0.46,luma)` 提取亮部并逐次衰减），再乘 `exp(-d*1.35)` 与
  `smoothstep(0.0,0.12,d)` 得到被巨构轮廓切开的放射状体积光束，强度随光源离画面中心
  的距离自动衰减、出视锥时归零。这是屏幕空间近似，不做真正的体积雾积分。

## 混凝土纹理（程序化生成 + 世界坐标三平面）

之前所有建筑物都是 `_mat(Color.WHITE, ..., true)` 的纯顶点色 `StandardMaterial3D`，
只剩一块块平涂色块，读不出混凝土的浇筑层、水痕与风化。工程没有外部资源，
`native.pck` 里只放 GDScript，热重载也是单文件模型，所以不能往包里塞贴图：
`_make_concrete()` 在 `_ready()` 里用 `FastNoiseLite` 现生成一张 256×256 `ImageTexture`，
`_concrete_mat()` 缓存一个 `ShaderMaterial` 并把纹理用 `set_shader_parameter()` 传进去，
三个建筑 `_emit()`（主巨构 / 巨环 / 无限墙与柱列）共用它；
地面、云海小人仍是原来的纯顶点色材质，不参与纹理。

纹理本体：粗噪声（seed 9137，freq 0.018，4 octaves）+ 细噪声（4421，freq 0.16），
每 64px 一道水平模板缝（`m<2.4 || m>61.6`，压暗 0.34，对应一层浇筑），
再用 `fine.get_noise_2d(fx*0.35, fy*0.04)` 沿 y 拉长 ~9 倍做竖向水痕（压暗 0.16），
最后 `generate_mipmaps()`。亮面偏暖、暗面偏冷的色相由 shader 的 `tint` 补。

shader 用 `MODEL_MATRIX`（对 `MultiMesh` 已含实例变换）算出真正的世界坐标 `v_world`
与 `v_wn`，`pow(abs(v_wn), vec3(4.0))` 归一化成三平面权重，`tri()` 按
`zy / xz / xy` 三个投影采样后加权。之所以必须走世界坐标：实例的缩放从
2600×26×14 的无限墙到 0.16×0.60×0.18 的小人零件差几个数量级，
用盒子的 UV 会让每块各自拉伸出一张放大的噪声，跨实例也接不上。
世界坐标让纹理按**米**铺、跨实例连续、缝与层对齐。

采样分两个尺度：`u_macro=64m` 给远景能读出的大尺度风化与浇筑分层，
`u_tile=6m` 给近处细颗粒；`v = 1.0 + 1.25*(macro-0.82) + 0.35*(fine-0.82)`
以 0.82（纹理均值）为中心做**不改整体明度**的对比度，
再按 `vc = w.x > w.z ? v_world.z : v_world.x` 每 12m 收一道竖向模板缝，
`ALBEDO = COLOR.rgb * clamp(v, 0.42, 1.45) * tint` 保留 `MultiMesh.use_colors`
的实例色（暗窗洞、暖窗、竖向肋、巨环冷灰→暖赭渐变都还在），
`ROUGHNESS=0.92` / `METALLIC=0`。

## 光照图烘焙（运行时程序化）

Godot 自带的 `LightmapGI` 用不上：它要网格 UV2 和 `LightmapGIData` 资源文件，
而这里全是 `MultiMesh` + 单文件热重载、pck 里只有 GDScript。所以自己烘焙一张
**世界空间光照图**：`_emit()` 在建筑材质分支顺手收下每个实例的 `{p,s,q}`，
`_ready()` 末尾的 `_bake_lightmap()` 一次性把这些静态体块栅格化成
256² 的 XZ 高度场（覆盖 ±700m、5.47m/texel，旋转实例取 `Basis(q).scaled(s)`
的世界 AABB 半长），再算两张可见度图，写进运行时生成的 RGBA `ImageTexture`：

| 通道 | 含义 | 算法 |
| --- | --- | --- |
| R | 顶面高度 / `BAKE_H=512` | 按实例 AABB 覆盖的 texel 写最大 `p.y+hy` |
| G | 天空可见度（AO） | 4 方向 × 半径 1/2/4 texel 取最大仰角正切，`1−0.85·occ/4` |
| B | 太阳可见度（贴地长阴影 / 间接光） | 沿 `SUN_DIR=(0.857,0.299,−0.419)` 步进 8×20m，高度场高于射线即 `0.30` |

烘焙完 `_apply_lightmap()` 把真图塞回混凝土与地面两个 `ShaderMaterial`；
几何先于烘焙完成，所以两材质先用 `_lm_or_placeholder()` 的 1×1「全天空」占位图。
`repeat_disable` + `filter_linear`（不生成 mipmap，保住高度场细节），
按 `v_world.xz` 取样，等于一张按米对齐、跨实例连续的光照图；
控制台会打 `[megastructure-bake] boxes=… sky=… sun=… occ=…` 便于核对烘焙结果。

混凝土 shader 把烘焙量折成**局部对比度**而不是全局压暗：
`hmask = 1-smoothstep(20,200,v_world.y)` 让 AO 只在低空生效
（2D XZ 光照图分不清 430m 墙的顶和底，不做高度修正会把整面墙压黑），
`baked = mix(1, ao, hmask)`，再乘 `mix(0.78,1.10,baked)`（接触阴影 / 天光）、
`mix(0.90,1.06,lm.b)`（太阳可见度）与 `gi` —— 由 `lm.b·baked` 在
冷青 `(0.94,0.98,1.06)` 与暖赭 `(1.06,1.01,0.95)` 之间插值，
相当于烘焙的间接光色彩溢出，正好接上「赭金逆光 × 青蓝阴影」的色相分离。
地面 `GROUND_GLSL` 用同一张图做接触阴影 `mix(0.45,1.10,ao)` 与
`mix(0.88,1.06,lm.b)`，长阴影落在巨构脚下。
**没有写 `AO` / `AO_LIGHT_AFFECT`**：试过直接喂给 Godot 的内置 AO，
XZ 光照图会把贴地遮挡套到整面墙，整屏亮度掉到 21.8（`nonBlackRatio` 0.52），
高度修正后仍掉到 29.4；改成只对 ALBEDO 做局部调制才有对比度而不掉亮度。

## 实时阴影收窄 + 立面阴影烘焙

**是 CSM**：Godot 4.3 的 `DirectionalLight3D` 默认 `directional_shadow_mode=2`
即 `SHADOW_PARALLEL_4_SPLITS`（PSSM / 4 级级联阴影），4096² atlas、
默认 `shadow_bias=0.1` / `shadow_normal_bias=2.0` / `shadow_blur=1.0`。
原来把 `directional_shadow_max_distance` 拉到 1400m、split 用 0.1/0.2/0.5，
等于让同一套级联从 0.16m 的小人腿一路管到 2600m 的无限墙和 430m 的立面：
近处 split 140m、最远 split 700m，2048² 每级摊到几十 cm/texel，
2m 的 normal_bias 又让接触阴影整体脱离物体，斜向 `look_at` 的光源方向
在正交投影下最容易出 acne 与条纹 —— 这就是「阴影质量很差」的来源。

按手机上大尺度场景的常规做法改成**近场 CSM + 远场烘焙**：

* 实时阴影只留 `directional_shadow_max_distance=90.0`，split 均分成
  0.25/0.50/0.75（22.5 / 45 / 67.5 / 90m），服务 1.8m 小人、车与脚下荒原；
  `shadow_normal_bias=0.80` / `shadow_bias=0.05` / `shadow_blur=2.0`。
  0.35 太小写实但会出 acne（实测全屏高频能量 7.289、非黑占比掉到 0.7485），
  2.0 又太保守（41.87 / 0.8702），0.80 是两者之间。
* 远场巨构的立面阴影独立烘焙成第二张图 `_bake_facade()`：
  按 `(x,y)` 索引的 256² 正交立面图，覆盖 x ∈ ±700m、y ∈ [0,512m]。
  先把 `bake_boxes` 里 `z_front ∈ [−400,−100]` 的体块（主巨构本体 / 退台 /
  裙房 / 扶壁 / 肋 / 窗格，排除无限墙与巨环）栅格化成「最靠前的表面 z」深度图，
  再对每个表面 texel 从表面前 1.5m 沿 `SUN_DIR` 步进 12×18m，
  与深度图比较得出太阳可见度（0.30 阴影 / 1.0 亮），写进 R 通道。
  逆光机位下正面本来就背光，烘焙结果 `surface=31373 / lit_surface=1614`
  （95% 立面在阴影里、只有冠部与 +x 边缘见光），正好是稳定、无锯齿的
  「暗主体 + 亮轮廓」，而不是 CSM 在 900m 立面上硬算出来的闪烁条纹。
* 混凝土 shader 对 z 朝向面（`w.z>0.40`）按
  `(v_world.x+BAKE_EXT)/(2·BAKE_EXT), v_world.y/BAKE_H` 取 `u_facade.r`，
  折成 `mix(0.92,1.14,fsun)` 乘进 ALBEDO，并让 `gi` 的色彩溢出也乘 `fsun`
  （阴影更冷青、亮边更暖赭）。地面与 XZ 光照图不变，两张图共用占位图与
  `_apply_lightmap()` 收口；纹理仍全是运行时生成，pck 不含贴图资源。

## 角色模型（CC0 二游 VRM + VRMA 动作 + 动画状态机 + MToon 渲染链）

角色换过六版、渲染链做过两轮：最初是 6 个纯黑 `BoxMesh` 实例；第二版是运行时 `Node3D` 关节层级 +
低分段原语（33 个 `MeshInstance3D`、背包/肩带/靴子/边缘光、`sin(t*2.6)` 驱动髋膝肩肘
四组关节、64² 径向 alpha 软接触阴影），依旧是一堆原语拼的，观感不合格；第三版用
上游 Tripo AI 生成的 65 骨骼长枪兵 GLB（裁剪到只有 `walk` 一段动画），不是二游风格，
而且动画与移动速度、状态完全不匹配。第四版整套换成 CC0 的 VRoid 二游角色 +
CC0 的 VRMA 动作库，并把重定向、状态机、步频匹配一次补齐。第五版补上第四版缺的
**原生二游渲染链**：第四版把 VRM/MToon 材质退化成了 `KHR_materials_unlit` 平涂并
按贴图均值硬提亮度，人物等于一张不吃光的纸片，眼线/睫毛的深红 `baseColorFactor`
还被亮度补偿冲掉；第五版把 17 组 MToon 参数、matcap 边缘光与头发高光贴图从上游
保留下来，运行时重建三段赛璐璐漫反射 + 反面外扩描边。第六版是**换模型**：VRoid
2018 官方样例「千驮谷筱」是默认预设校服，几何密度与造型都撑不起二游角色；换成
CC0 的 `Pink Claw-Clip Girl`（VRoid 建模 + Blender 收尾）：樱粉半扎发抓夹、青色眼睛、
白羽绒外套 / 米色开衫 / 黑色短裙，63,498 tris（翻倍）、8 蒙皮 / 511 骨骼头发裙摆链、
27 组 MToon 材质、83 表情 / 1265 morph target。渲染链、重定向、状态机、步频匹配
整套保留并适配：新增 `_SphereAdd` / `_EmissionMap` 通用槽位提取（跳过 8×8 黑占位图）
与 MToon 参数化边缘光（`_RimColor` / `_RimLift` / `_RimFresnelPower`）。
第七版不换模型，而是按「卡通渲染风格」把管线补齐：接上 `_BumpMap` 法线图与
`_OutlineWidthTexture`、把均匀 fresnel 白边换成随太阳/人物朝向走的定向冷暖边缘光、
纯黑描边换成底色染色 + 太阳冷暖偏移的彩色线、硬质件独立高光带（见
「卡通渲染管线（本版补齐）」）。

### 资产从哪来、为什么不进仓库

* 模型 `pink_vtuber_vrm0.vrm`：`H0541yomi/pink-vtuber` 的
  `out/pink_vtuber_vrm0.vrm`，VRM 0.x「Pink Claw-Clip Girl」。仓库 README 明确
  **CC0 / Use, edit, stream, sell, redistribute / No credit needed**，内嵌 meta 也是
  `licenseName=CC0`、`commercialUssageName=Allow`，`reference` 注明
  「Made with VRoid Studio (pixiv Inc.) and Blender」。26,310,724B、sha256
  `aa849a42442325b93c75878b91658b1e2ef41bcfe739fb1fae3e9b7d5216a808`；
  519 节点 / 8 蒙皮网格 / 511 骨骼 / 27 材质 / 33 贴图 / 63,498 tris /
  1.627m 高 / 83 组表情 / 1265 个 morph target。
  同仓库另有 VRM 1.0 版 `pink_vtuber.vrm`；选 0.x 是为了沿用已验证的
  VRMA → VRM 0.x 重定向链，不引入第二套坐标系。
  之前用的是 pixiv / VRoid 官方 CC0 样例 `Sendagaya_Shino.vrm`（15,074,328B、
  31,211 tris / 148 骨骼 / 17 材质），换掉的原因就是造型与细节都不够。
* 动画 `idle-01.vrma` / `walk.vrma` / `run-slow.vrma`：VRMA 1.0，
  `SanHsien/voxavatar` 的 `public/assets/manifest.json` 逐条标注 **CC0 1.0 Universal**
  （`sashii`「Sachi VRMA 1」；`walk`/`run-slow` 由 sashii 重定向自 JenJell 的 Josie 动作）。
  下载后按清单 sha256 逐条核对。
* 沿用仓库既有做法（`three/long-wind/build.mjs`、`unsung-vale/build.mjs`）：
  `three/megastructure/build.mjs` 由 `three-watch.mjs` 的 `build()` 每轮部署调用，
  `ensureWalkerSources()` 缺什么从 GitHub contents/git blob 拉到 gitignored 的
  `dl/megastructure/`，`buildWalker()` 合成 `walker.glb` 直接写进部署目录；
  输出不变就不重写，可重复执行。上游拉不到时只跳过角色资产，**不让整轮部署失败**
  （否则 `__build` 不 bump、热重载也停了），游戏回落程序化人形。
* `buildWalker()` 是纯函数，CLI 可单独跑
  `node scripts/stage-megastructure-walker.mjs [输出路径]` 复现：
  丢掉法线/缩略图、VRM 扩展、1265 个 morph target、表情与视线通道，保留 23 张
  basecolor + 头发高光图，并把 27 组 `VRM/MToon` 材质参数写进
  `asset.extras.wb_mtoon`，重建 glTF JSON + BIN（4 字节对齐），
  26MB → 5,809,372B、md5 `02f8e99aa946036adc3e11fccffbf767`，
  内含 `idle`(50 轨) / `walk`(51 轨) / `run`(37 轨) 三段动画。
* **不再写 `KHR_materials_unlit`、也不再改 `baseColorFactor`**：unlit 让角色完全不吃
  场景光，亮度补偿（暗贴图 ×1.55）又把眼线/睫毛的深红 `baseColorFactor` 覆盖掉，
  这是第四版「狗模型」的根因。现在材质走标准 PBR 描述，GLTFDocument 生成带
  `albedo_texture` / `albedo_color` 的 `StandardMaterial3D`，运行时按材质名换成
  MToon 风格 shader（见下）。
* `.gitignore` 忽略 `three/megastructure/walker.glb`，仓库不含任何上游二进制；
  `universe-serve.mjs` 的 `.glb → model/gltf-binary` MIME 已就位。

### VRMA → VRM 0.x 重定向（照 pixiv/three-vrm 的完整链路）

VRMA 是 VRM 1.0 归一化人形骨架的动画，通道值是**归一化 T-pose 骨架上节点的绝对
局部旋转**（例如 `LeftUpperLeg` 静止旋转约 180° Y），直接贴到 VRM 0.x 的原始骨骼
会把腿拧到背后。按 `three-vrm` 的三段代码复现，不靠猜：

1. `VRMAnimationLoaderPlugin._parseAnimation`：把通道值换算成世界空间增量旋转
   `a' = p * a * w⁻¹`（`p` = 父人形骨骼世界旋转，`w` = 该骨骼世界静止旋转）；
   hips 位移按 hipsParent 世界矩阵变换。
2. `createVRMAnimationHumanoidTracks`：VRM 0.x 是 −z 朝前，旋转四元数做 180° Y 翻转
   `(x,y,z,w)→(−x,y,−z,w)`；hips 位移翻 x/z、y 不变，整体乘
   `humanoidY / restHipsPosition.y`（这里 `0.94216 / 0.90799 = 1.0376`）。
3. `VRMHumanoidRig.update()`：贴回原始骨架 `raw = P⁻¹ * rig * P * restQ`
   （VRoid 0.x 所有节点静止旋转都是单位四元数，所以这一步恒等）。
   通道目标按 `VRMC_vrm_animation.humanoid.humanBones` 映射到 VRM 的
   `VRM.humanoid.humanBones` 节点，未映射的 `left/rightThumbMetacarpal` 跳过。

另给 `idle` 补了 46 条带极小幅摆动（<0.12°）的「静止姿态」轨：glTF 导入器会把
恒等于绑定姿态的整条轨优化掉，补完之后 Godot 才导入 49 条 idle 轨
（walk 48、run 20），walk/run → idle 交叉淡入时腿、脊柱、手指都会拉回静止姿态。

### MToon 赛璐璐渲染链（参考 `V-Sekai/godot-vrm` 的 Godot-MToon-Shader）

VRoid / VRM 的 `VRM/MToon` 就是二游角色的行业标准材质：分段漫反射 + `_ShadeColor`、
`_ShadeShift` / `_ShadeToony`、`_SphereAdd` 球面 matcap 边缘光、头发高光与
`_OutlineWidth` / `_OutlineColor` 反面描边。Godot 的 `GLTFDocument` 不认 `VRM` 扩展，
所以不能靠导入器「自动」拿到这套效果，必须自己接：

1. `buildWalker()` 从 `extensions.VRM.materialProperties` 抽出 27 组参数
   （`sh / ss / st / sg / ii / ow / oc / co / am / ds / rim / spe / hair / eye`，
   加 `rc / rl / rp` 参数化边缘光、`owt` 描边宽度图、`mt` 金属硬质件标志），
   连同 `wb_materials` 材质名表写进 `asset.extras`；`_BumpMap` 写成 glTF
   `normalTexture`（跳过 8×8 `Shader_NoneNormal` 占位图，26 个表面里 8 个有真法线图），
   `_OutlineWidthTexture` 也按槽位取（4 组脸部材质，256²）；
   卡通渲染链就是要靠这些槽位把色阶、发丝起伏与线宽贴回模型，不能只留 basecolor。
   `textureProperties._SphereAdd`（VRoid 导出叫 `Matcap_Rim` / `Matcap_RimHair`，
   Blender 收尾的自制模型叫 `MatcapWarp`）与头发 `_EmissionMap` 高光图按槽位取，
   **跳过 8×8 的 `Shader_NoneBlack` / `MatcapWarp` 黑占位图**（否则把假 matcap
   挂进 shader 会把边缘光整条乘成 0）。新模型没有真 matcap，因此补上 MToon 的
   参数化边缘光：`_RimColor` × `min(1, fresnel + _RimLift)`，指数取
   `_RimFresnelPower`（钳到 64），与 matcap 项相加。
2. `_apply_mtoon(state, sc)` 用 `GLTFState.get_json()` 读回 extras，
   `get_images()` + `json.textures[i].source` 取回 matcap/高光贴图；遍历
   `find_children("*", "MeshInstance3D")` 的 26 个表面，按 `resource_name` 找到参数，
   把 `StandardMaterial3D` 换成自定义 `spatial` shader。四种 `render_mode` 变体
   （`cull_back` / `cull_disabled` / `blend_mix` × cull）对应 MToon 的
   `_BlendMode` 与 `doubleSided`；MASK 材质在 fragment 里 `discard` 做 alpha 裁切。
3. shader 里先用 `TANGENT/BINORMAL/NORMAL` 把 `normalTexture` 解到视空间法线
   （`u_has_normal` 控制，26 表面中 8 个有真法线图），再用 `INV_VIEW_MATRIX`
   还原 `N` / `VIEW` 到世界空间。按 `SUN_DIR` 算 `lam = dot(N,L)*0.5+0.5`，
   `shifted = clamp(lam*grade + shift + 0.5, 0, 1)`，`s = clamp((shifted-0.5)/
   max(0.06, 1-toony) + 0.5, 0, 1)` 收窄明暗过渡带，再 `floor(s*3 + 0.15)/2`
   量化成 3 段赛璐璐明度；`shadeColor` 向白混 0.72、叠 `0.08 + indirect*0.8`
   环境项与 1.18 曝光（脸/眼材质把最低明度钳到 0.62，保持二游脸部的平亮）。
   matcap 用视空间法线作球面 UV 乘 `(1 - dot(N,V))^rp` 的 fresnel；
   头发叠 Blinn-Phong 窄高光 × `_spe` 图，`mt=1` 的拉链/扣件/发夹叠
   `pow(ndh, 96)` 的硬高光带，跟软布料拉开材质层次。
4. 描边用**反面外扩**：`inst.duplicate(0)` 复制 `MeshInstance3D` 与
   `mesh.duplicate()`，保留相对 `skeleton` NodePath，逐表面挂
   `render_mode unshaded, cull_front` 的 shader，`vertex()` 里
   `w = u_width * texture(u_owt, UV).r`（4 组脸部宽度图，256²）后
   `VERTEX += NORMAL * w`（蒙皮由 Godot 自动注入，见自检 `skinned=8`）。
   fragment 不再是纯黑：`_OutlineColor` 本身是发色/肤色系的深色，
   按底色染 0.35、按太阳方向做冷暖偏移（`vec3(0.74,0.84,1.0)` →
   `vec3(1.06,0.95,0.88)`）、受光侧叠一点暖边缘光。
   `_OutlineWidth` 在 0.04…0.14 之间，`OUTLINE_GAIN=0.16`；
   `_sync_outline_width()` 每帧按 `dist` 刷新宽度（MToon
   `_OutlineWidthMode=ScreenCoordinates`）并同步人物朝向给定向边缘光。

`--wb-toon` 自检打印实际生效数量，不是靠肉眼看画面：

```
[megastructure-toon] surfaces=26 outlines=8 skinned=8 params=27 shaders=4 bands=3 normals=8 widthmaps=4 metals=5
[megastructure-toon-check] surfaces=26 outlines=8 skinned=8 params=27 shaders=4 outline_mats=26 normals=8 widthmaps=4 metals=5
```

法线图 8 个、描边宽度图 4 个、金属硬质件 5 个都是硬数字：说明赛璐璐色阶
真的落在发丝/皮肤的法线起伏上、脸部线宽真的由 `_OutlineWidthTexture` 逐 UV 控制，
而不是把参数写在代码里却没接上资产。

`skinned=8` 是硬校验：描边副本必须仍挂在 `Skeleton3D` 上且 `ArrayMesh` 带
`ARRAY_FORMAT_BONES`，否则会退化成绑定姿态的静态鬼影。调试期踩过的两个坑：
Godot shader 语言不支持 `uniform float a, b, c;` 逗号声明（拆成单条），
`const X := \` 单独一行接字符串也不合法（要用 `+ "..."` 续行）。

同机位角色变化像素（旧 unlit 平涂 → 本版 MToon，x 520…760 / y 250…560）
2,716 个像素、平均亮度 135.1 → 115.1；明度直方图从
`117,825,517,144,32,46,89,946` 变成 `374,898,442,134,39,19,38,772`：
暗面/描边像素与中间调赛璐璐色阶都明显增多，紧裁剪区域量化色数 100 → 131，
即三段明度与描边真的落到了像素上，而不是简单调亮/调暗。

### 卡通渲染管线（本版补齐）

上一版只有「三段明度 + 反面描边 + 均匀 fresnel 白边」，法线图、描边宽度图、
定向光方向、硬质件材质层次全都没接；用户要的是**整条卡通渲染管线**，不是再调一次亮度。
本版按 MToon / 二游成品的常规做法一次补齐四件事：

1. **法线进色阶**：staging 把 `_BumpMap` 写成 glTF `normalTexture`，
   `GLTFDocument` 给蒙皮网格生成 `TANGENT/BINORMAL`，shader 用
   `mat3(TANGENT, BINORMAL, NORMAL)` 还原切线空间法线后参与 `shadeShift/shadeToony`
   的明暗边界。发丝、脸颊、羽绒服的起伏现在会改变色阶位置，而不是贴着插值法线平涂。
2. **定向边缘光**：`u_char_fwd` 每帧由 `face_yaw` 推出，取 `right = up × fwd`，
   太阳在角色左右哪一侧决定轮廓暖（`TOON_RIM_WARM=(1.00,0.72,0.54)`）或
   冷（`TOON_RIM_COOL=(0.42,0.62,1.00)`，呼应云海冷色），
   `back = dot(fwd, -L)*0.5+0.5` 控制逆光强度；`_RimLift` 项被
   `pow(1-dot(N,V), 2)` 门控，只在轮廓附近生效，不再整块给角色染色。
3. **彩色 + 逐 UV 宽度描边**：`_OutlineWidthTexture` 在 vertex 里调制外扩量，
   脸部 256² 宽度图让眼线/睫毛只在需要处留线；outline fragment 用
   `_OutlineColor` × 底色染 × 太阳冷暖偏移，受光侧补暖高光，取代纯黑描边。
4. **材质分层**：`mt` 标出拉链 / 齿链 / 按扣 / 发夹 / 颈饰等硬质件，
   走 `pow(ndh, 96)` 硬高光带；头发仍走 `_spe` 发丝遮罩的「天使环」，
   软布料不吃镜面。

同机位角色裁剪区（x 615…680 / y 380…500、第 25 帧）指标：量化色数
56 → 129、冷色像素占比 0 → 0.0019、明度直方图中间调
`(hist[2..4])` 731 → 865，平均亮度 83.12 → 82.67 基本不变 —— 亮度没被抬，
增加的是色阶层次、冷暖轮廓与线宽变化，这才是卡通渲染该有的变化方向。

### 运行时加载 + 动画状态机

`_figure()` 末尾调 `_load_character()`，从 `CHAR_URL`（与 `boot.gd` 同一个本地服务目录
`18082/megastructure/walker.glb`）用 `HTTPRequest` 拉字节，成功则
`GLTFDocument.append_from_buffer()` + `generate_scene()` 挂到 `figure_root`：

* `req.use_threads = true` 是必须的：默认逐帧轮询一次只收 64KB，软件渲染/低帧率下
  7MB 要上百帧；线程模式后台一次收完再回调，手机上也能立刻出现角色。
* `CHAR_SCALE=1.094`：VRM 绑定高 1.645m × 1.094 ≈ 1.78m（`Body` 变换后 AABB
  1.7806m），对得上 `PLAYER_R=0.8`、相机 1.35m `look_at`。
* `CHAR_FACING=PI`：VRM 0.x 正面 −z，转 PI 对齐 `figure_root` 的 +z 前方，
  第三人称相机看到的是**背面**。
* `figure_body.visible=false` 让程序化身体退位，贴地软阴影与那辆车继续用。
* 网络失败 / HTTP 非 200 / glTF 解析失败都打印 `keep procedural` 并保留程序化人形，
  离线照样能玩；pck 仍只有 GDScript，热重载仍是改一个 `.gd` 就换画面。

**状态机不是「永远循环 walk」**：`_setup_char_anim()` 建一棵 `AnimationTree`，
`AnimationNodeBlendTree` 里放 `AnimationNodeStateMachine`（idle/walk/run 三个
`AnimationNodeAnimation` 状态、6 条双向 `AnimationNodeStateMachineTransition`、
`xfade_time=0.22`），外层套 `AnimationNodeTimeScale` 调步频；三段片段都显式设
`Animation.LOOP_LINEAR`（glTF 导入默认不循环）。

`_step_player()` 每帧用**实际位移**算 `move_speed`（撞墙顶住、沿墙滑动、暂停都自动
归零），`_sync_char_anim()` 只按它决定状态并 `travel()` 走图上的过渡：

| 实测速度 | 状态 | `AnimationNodeTimeScale` |
| --- | --- | --- |
| `< 0.12` m/s（暂停 / 顶墙） | `idle` | 暂停时 0（冻结姿态），否则 1.0 |
| `0.12 … 2.1` m/s（自动漫游 / 轻推摇杆） | `walk` | `clamp(v / 1.6, 0.55, 1.5)` |
| `>= 2.1` m/s（摇杆推到底） | `run` | `clamp(v / 2.9, 0.7, 1.4)` |

摇杆推到底时 `_step_player()` 把速度放大到 `RUN_NOMINAL=2.9` m/s，状态机才真的
有 run 可切；步频按名义速度归一，脚掌推进与人物位移同步，不再原地滑步。
`AnimationTree` 对未覆盖的轨自动回落绑定姿态，交叉淡入不会残留上一帧姿势。

`--wb-anim` 自检按帧走完整输入链路（不直接改 `char_state`）：自动漫游 → 推满摇杆
→ 松手暂停，日志依次出现

```
[megastructure-anim] tree ready states=["idle", "walk", "run"] xfade=0.22
[megastructure-char] loaded bytes=7179024 bones=148 clips=["idle", "run", "walk"]
[megastructure-anim] idle -> walk speed=1.60
[megastructure-anim] walk -> run speed=2.90
[megastructure-anim] run -> idle speed=0.00
```

同机位角色区（x 560…720 / y 360…560）对比上一版长枪兵 GLB 与本版二游 VRM：

| 指标（f0 / f16 / f31） | 上一版 GLB | 本版二游 VRM |
| --- | --- | --- |
| 区域亮度标准差 | 28.37 / 33.10 / 35.31 | 45.11 / 39.16 / 42.60 |
| 区域平均亮度 | 36.27 / 40.22 / 42.38 | 40.46 / 37.44 / 38.84 |
| 区域帧间动作差（f0→f8 / f0→f31） | 16.97 / 18.47 | 7.49 / 9.65 |

平涂贴图本来色块少（区域量化色数约 94~101，上一版写实贴图 258~307），换来的是
二游该有的干净轮廓；亮度标准差提高 1.4 倍，暗制服不再糊进背景。全屏三套 MMO 自检
`shots-vrma-base` `10.783` / `shots-vrma-left` `12.277` / `shots-vrma-look` `37.624`
全 `verdict: ok`，`--wb-collide` 逐字不变（`inside=0 past_wall=0`），
`--main-pack` pck 渲 24 帧 `10.410 / ok`、无 shader 编译报错、只一次冷启动 swap，
日志两次都出现 `[megastructure-char] loaded bytes=7179024 bones=148 clips=["idle", "run", "walk"]`。

## 第三人称漫游（默认）

进出游戏默认是**第三人称**，不再是自动播放的镜头：`film=false`、`yaw=PI`（朝向 −z 的巨构）、
`pitch=0.18`、`dist=9.0`。`_apply_camera()` 的第三人称分支把相机放在
`figure_pos - _forward() * (dist*cos(pitch))`，高度 `figure_pos.y + 1.6 + dist*sin(pitch)`，
`look_at` 小人前方 8m（`figure_pos + (0,1.35,0) + fwd*8`），于是巨物始终在画面深处、
小人留在下三分之一。

操控照搬仓库里现成的第三人称模板 `three/unsung-vale/native/unsung_vale.gd` 与
`shared/godot/web_fps_touch_base.gd`（前者 HUD 就写着「左下摇杆行走 · 右侧拖动转视角」），
而不是自己发明的**对称双摇杆**。最初那版左右各一个浮动摇杆、右侧还要按角速度积分，
手机上手感很差；MMO 手机端惯例是**左侧一个固定摇杆 + 右半屏自由滑动即时转视角**。

* **左下固定摇杆**：`JoystickLayer` 只画左下角一个底座圆环 + 把头，右半屏保持干净。
  屏幕左侧 `STICK_ZONE=0.4` 归属摇杆，`STICK_R=84` 像素、`STICK_DEAD=0.12` 死区；
  按**固定基座中心**算偏移（`_apply_stick()`），按下点就决定方向，不用去找浮动原点。
  摇杆只**接管方向**，不决定走不走：松手后回到 `face_yaw` 方向的极慢自动漫游。
* **右半屏自由拖动转视角**：`look_id` / `look_last` 累计增量，
  `yaw -= rel.x * LOOK_SENS`（`0.005` rad/像素，模板同值）、
  `pitch = clampf(pitch + rel.y * LOOK_PITCH, ...)`。拖多少转多少、即时响应，
  不是摇杆的角速度积分，也没有第二个底座。
* **相机与人物朝向分离**（MMO 的关键手感）：`yaw` 只管相机方位，摇杆向量按相机
  `yaw` 拆成 `fwd`/`right` 得到移动方向，`face_yaw = lerp_angle(...)` 平滑转向该方向，
  `_pose_figure()` 用 `face_yaw` 而不是 `yaw`。于是可以一边绕着人物转镜头一边走路，
  人物朝行进方向转身。
* 输入用 `_input` 而不是 `_unhandled_input`：`shared/godot/web_fps_touch_base.gd`
  已注明带全屏 HUD/Control 的工程里触摸衍生输入会被先消费，后者收不到。
  触摸 `InputEventScreenTouch`/`InputEventScreenDrag` 与鼠标事件走**同一套**
  `_stick_press()` / `_stick_drag()` / `_stick_release()`，鼠标用 id `-1`。
  `_to_third()` 保证任何摇杆/拖动操作都自动脱离电影模式。
* **滚轮 / 双指缩放**改跟距 `dist`（4…60m），拉远拉近不改变小人本身的尺度感；
  **轻点**切 `walking`，暂停时 `t` 与移动一起停。
* **左下按钮** `_toggle_film()` 在第三人称与电影分镜间切换，按钮文字由 `_sync_btn()` 同步
  （`镜头：第三人称（点看电影）` / `镜头：电影（点回第三人称）`）；HUD 显示当前模式、
  fps 与「左下摇杆行走 · 右侧拖动转视角 · 轻点暂停/继续」。

### 贴地碰撞：小人不会穿墙

场景全是 `MultiMesh` 实例、没有物理碰撞体，所以按贴地实心体的 **x/z 矩形**做轻量阻挡
（`_build_blockers()` / `_blocked()`），`PLAYER_R=0.8` 膨胀矩形模拟小人半径：

| 阻挡 | x | z |
| --- | --- | --- |
| 无限墙（2600×14，含 72 根柱列） | −1300…1300 | −80…−60 |
| 主巨构 + 裙房 + 扶壁连成一片 | −450…450 | −345…−106 |
| 那辆 4.2m 的车 | 31.9…36.1 | 47.05…48.95 |

巨环整条挂在 170m 以上高空，不列。`_step_player()` 先算目标点，命中阻挡则试
**分轴沿墙滑动**（x-only / z-only），撞角也不卡死；正面顶住时摇杆就顶着墙
（MMO 正常行为），自动漫游则让 `face_yaw` 以 2.4 rad/s 掉头沿墙走，避免尺度标尺站死。
墙与裙房之间 `z ∈ (−106, −80)` 留 26m 空隙可走。

## 电影分镜（左下按钮切换）

`TIMELINE` 8 段、`DURATION=64s`，循环播放，段间**不黑场**（只有片头淡入、片尾淡出）：

| 段 | 秒 | 镜头 |
| --- | --- | --- |
| `f_void` | 0–9 | 极远景，把整个巨构放进环境 |
| `f_scale` | 9–18 | 广角找到那个小人，建立尺度差 |
| `f_low` | 18–27 | 1.6m 低机位仰拍 |
| `f_edge` | 27–35 | 前景遮挡 + 缓慢推进 |
| `f_arc` | 35–43 | 巨环弧线扫过天空 |
| `f_wall` | 43–51 | 无限墙柱列 |
| `f_top` | 51–58 | 高处俯瞰云海 |
| `f_away` | 58–64 | 拉远、留白、淡出 |

每段按 `_ease3` 在 8–9 秒内朝目标缓慢推进 18–90m；`_drift()` 加约 0.09° 的手持漂移，
作用在 `lookAt` 目标上。电影模式下轻点暂停，摇杆/右侧拖动/滚轮/双指缩放会经
`_to_third()` 切回第三人称，左下按钮再切回电影。

## 出包与自检

`meta.json` 的 `runtime=godot-vulkan` 让 App 大厅点开后从 `18082/megastructure/native.pck`
下载 pck 交给内嵌 Godot 引擎；`index.html` 只是大厅清单需要的入口占位。
`scripts/ensure-universe.mjs` 的 guard 会自动发现 `three/<id>/` 并起 `three-watch.mjs` 部署。

### 运行时热重载：改 GDScript 不用重新进游戏

`--main-pack` 在 Godot 引擎启动时固定，pck 里的脚本无法被覆盖，所以 App 侧
`MainActivity.launchEmbeddedGodotAsync()` 只在进入游戏时下载一次 pck。
为去掉「每次重新进游戏看效果」，pck 里放了一个极小的 **bootloader**：

* `native/main.tscn` 的根节点挂 `boot.gd`（不再是 `megastructure.gd`）；
  `boot.gd` 把整个场景放在 `World` 子节点上，脚本用
  `preload("res://megastructure.gd")` 的 pck 内置版本兜底。
* `HTTPRequest` 每 1.5s 轮询 `18082/megastructure/__build`（Web 通道同一份构建号），
  `three-watch.mjs` 的 `deploy()` 会把 `native/*.gd` 以同名文件部署到游戏目录根，
  且 `snapshot()` 递归覆盖 `native/`，所以改一个 GDScript 就会 bump `__build`。
* **首次启动也拉一次源码**（`build.is_empty() or text != build` 都进入拉源码分支），
  保证冷启动就同步到部署目录的最新版本；之后只在构建号变化时再换。
  早期版本首次只记录构建号就 return，导致旧 pck 冷启动会一直用内置脚本，
  必须等进入游戏之后恰好又有一次 `__build` 变化才会换画面。
* 拉到 `megastructure.gd` 源码后 `GDScript.new()` → `source_code` →
  `reload()` 动态编译，用 `can_instantiate()` 校验通过后 `_swap()`：
  摘掉旧 `World`、`queue_free()`、新建 `Node3D` 挂新脚本再 `add_child()`，
  触发新脚本的 `_ready()` 整场景重建。网络失败、解析失败一律保留当前画面并回退内置脚本。
* 于是**改 GDScript 后运行中的游戏直接换画面**：不用重新进游戏、不用重新导出 pck、
  不需要新 APK（只有第一次拿到带 bootloader 的 pck 需要进一次游戏）。
  `_swap()` 是整场景重建，新脚本的 `t` 从 0 开始，所以换脚本后镜头时间线回到片头，
  会经过一帧极短的淡入（`f_void` 的 fade）。

`universe-serve.mjs` 的 MIME 表补了 `.gd → text/plain; charset=utf-8`；
本机验证脚本仍是 Xvfb 直渲 `native/` 源码工程，从来不需要重启 App。

热重载实测：单次 40 帧 @2fps 渲染**不重启进程**，运行中把部署目录的
`HORIZON` 改成纯红并 bump `__build`，日志出现
`[megastructure-hot] swapped to live script swaps=2`，画面从 f12 的
`rb=14.87 / warm=0.403` 变成 f20 的 `rb=68.37 / warm=0.794`；同一测试在
`--main-pack` 导出的 pck 上结果一致（f12 `rb=14.87` → f20 `rb=68.37`），
证明 `.gd.remap` / `.gdc` 的导出脚本动态编译路径也走得通。

冷启动热重载实测（`--main-pack` 导出的 pck，不注入任何改动、不 bump `__build`）：
日志出现 `[megastructure-hot] swapped to live script swaps=2`，`verdict: ok`、
末帧 luma 35.84 / std 34.13 / 119 色，与工程源码快渲一致。也就是**进入游戏后
1.5s 内自动换成部署目录的最新脚本**，不再依赖进入之后恰好有一次构建号变化。

```
node scripts/export-native-pck.mjs --only=megastructure
node scripts/godot-shot.mjs --project three/megastructure/native --frames 128 --fps 2 \
  --out /root/workspace/shots-mega-v4-final
node scripts/png-pixels.mjs /root/workspace/shots-mega-v4-final

# 第三人称快渲 / 长渲
node scripts/godot-shot.mjs --project three/megastructure/native --frames 24 --fps 4 \
  --out /root/workspace/shots-mega-tp
node scripts/godot-shot.mjs --project three/megastructure/native --frames 64 --fps 2 \
  --out /root/workspace/shots-mega-tp-long

# MMO 操控自检：Xvfb 没有可用触摸注入，用 -- --wb-stick=left|look 走完整输入链路
# left 模拟按下摇杆并推侧向，look 模拟右半屏持续拖动（走 _stick_drag 同一换算）
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-fix-base
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-fix2-left --godot-args '--wb-stick=left'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-fix2-look --godot-args '--wb-stick=look'
node scripts/png-pixels.mjs /root/workspace/shots-fix-base
node scripts/png-pixels.mjs /root/workspace/shots-fix2-left
node scripts/png-pixels.mjs /root/workspace/shots-fix2-look

# 角色模型验收：基线 / 左摇杆 / 右侧拖动，三套都必须 verdict ok
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-char-base
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-char-left --godot-args '--wb-stick=left'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-char-look --godot-args '--wb-stick=look'
node scripts/png-pixels.mjs /root/workspace/shots-char-base
node scripts/png-pixels.mjs /root/workspace/shots-char-left
node scripts/png-pixels.mjs /root/workspace/shots-char-look

# GLB 人物验收：先部署角色资产（build.mjs 也会由 three-watch 自动调用）
node three/megastructure/build.mjs /root/workspace/godot-web/megastructure
curl -s -o /dev/null -w 'walker.glb %{http_code} %{size_download}\n' \
  http://127.0.0.1:18082/megastructure/walker.glb
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-glb-base
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-glb-left --godot-args '--wb-stick=left'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-glb-look --godot-args '--wb-stick=look'
node scripts/png-pixels.mjs /root/workspace/shots-glb-base
node scripts/png-pixels.mjs /root/workspace/shots-glb-left
node scripts/png-pixels.mjs /root/workspace/shots-glb-look
# 应打印：[megastructure-char] loaded bytes=2984388 bones=65 walk=2.33333325386047

# 二游 VRM + VRMA 动画状态机验收（本版）
node scripts/stage-megastructure-walker.mjs
node three/megastructure/build.mjs /root/workspace/godot-web/megastructure
curl -s -o /dev/null -w 'walker.glb %{http_code} %{size_download}\n' \
  http://127.0.0.1:18082/megastructure/walker.glb
# 状态机自检：按帧走完整输入链路，日志应依次 idle->walk / walk->run / run->idle
node scripts/godot-shot.mjs --project three/megastructure/native --frames 24 --fps 4 \
  --out /root/workspace/shots-anim-sm --godot-args '--wb-anim'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-vrma-base
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-vrma-left --godot-args '--wb-stick=left'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-vrma-look --godot-args '--wb-stick=look'
node scripts/png-pixels.mjs /root/workspace/shots-vrma-base
node scripts/png-pixels.mjs /root/workspace/shots-vrma-left
node scripts/png-pixels.mjs /root/workspace/shots-vrma-look
# 应打印：[megastructure-char] loaded bytes=7179024 bones=148 clips=["idle", "run", "walk"]

# MToon 赛璐璐渲染链验收（本版）
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-toon-base --godot-args '--wb-toon'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-toon-left --godot-args '--wb-stick=left --wb-toon'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-toon-look --godot-args '--wb-stick=look --wb-toon'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-toon-anim --godot-args '--wb-anim --wb-toon'
node scripts/png-pixels.mjs /root/workspace/shots-toon-base
# 应打印：[megastructure-toon] surfaces=67 outlines=3 skinned=3 params=17 shaders=4 bands=3
# 应打印：[megastructure-toon-check] surfaces=67 outlines=3 skinned=3 params=17 shaders=4 outline_mats=67
# 四套 diff 2.807 / 12.448 / 34.347 / 9.829 全 verdict ok；pck 渲 26 帧 9.903 / ok

# 换模型验收（本版）：Pink Claw-Clip Girl
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-pink-base2 --godot-args '--wb-toon'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-pink-left --godot-args '--wb-stick=left --wb-toon'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-pink-look --godot-args '--wb-stick=look --wb-toon'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-pink-anim --godot-args '--wb-anim --wb-toon'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-pink-collide --godot-args '--wb-collide'
# 应打印：[megastructure-char] loaded bytes=5809372 bones=511 clips=["idle", "run", "walk"]
# 应打印：[megastructure-toon-check] surfaces=26 outlines=8 skinned=8 params=27 shaders=4 outline_mats=26
# --wb-anim 依次 idle->walk(1.60) / walk->run(2.90) / run->idle(0.00)
# --wb-collide：wall/body inside=0 past_wall=0
# 四套 diff 10.012 / 12.523 / 34.431 / 10.031 全 verdict ok；pck 渲 26 帧 10.012 / ok

# 卡通渲染管线验收（本版）
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-toon-base --godot-args '--wb-toon'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-toon-left --godot-args '--wb-stick=left --wb-toon'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-toon-look --godot-args '--wb-stick=look --wb-toon'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-toon-anim --godot-args '--wb-anim --wb-toon'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 26 --fps 4 \
  --out /root/workspace/shots-toon-collide --godot-args '--wb-collide'
# 应打印：[megastructure-toon] ... normals=8 widthmaps=4 metals=5
# 应打印：[megastructure-toon-check] ... outline_mats=26 normals=8 widthmaps=4 metals=5
# --wb-anim 依次 idle->walk(1.60) / walk->run(2.90) / run->idle(0.00)
# --wb-collide：wall/body inside=0 past_wall=0
# 五套 diff 10.012 / 5.059 / 11.487 / 2.875 / 2.875 全 verdict ok
# --main-pack pck 渲 26 帧 2.875 / ok、无 shader 编译报错
# 注：ensure-universe 的 three-watch guard 会周期性 bump __build，一次渲染里出现
#     2~3 次冷启动 swap 重置 t，首末帧 diff 因此比上一版低；verdict 仍全 ok。

# 立面阴影烘焙 + 近场 CSM 验收：同上三套
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-fac-final-base
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-fac-final-left --godot-args '--wb-stick=left'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-fac-final-look --godot-args '--wb-stick=look'
# 应打印：[megastructure-facade] lightmap=256x256 lit=35777/65536 surface=31373 lit_surface=1614

# 光照图烘焙验收：同上三套，另看控制台 [megastructure-bake] 的 sky/sun/occ
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-lm-final-base
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-lm-final-left --godot-args '--wb-stick=left'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-lm-final-look --godot-args '--wb-stick=look'
DISPLAY=:99 /root/workspace/.godot-bin/Godot_v4.3-stable_linux.arm64 \
  --headless --main-pack three/megastructure/native.pck --quit-after 2 -- --wb-collide
# 应打印：[megastructure-bake] boxes=3762 lightmap=256x256 texel=5.47m sky=0.929 sun=0.884 occ=8486

# 混凝土纹理验收：基线 / 左摇杆 / 右侧拖动，三套都必须 verdict ok
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-tex4-base
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-tex4-left --godot-args '--wb-stick=left'
node scripts/godot-shot.mjs --project three/megastructure/native --frames 32 --fps 4 \
  --out /root/workspace/shots-tex4-look --godot-args '--wb-stick=look'
node scripts/png-pixels.mjs /root/workspace/shots-tex4-base
node scripts/png-pixels.mjs /root/workspace/shots-tex4-left
node scripts/png-pixels.mjs /root/workspace/shots-tex4-look

# 碰撞自检：从墙前 / 空隙直冲墙体跑 1200 步，断言从不进入阻挡矩形、不越过墙面
DISPLAY=:99 /root/workspace/.godot-bin/Godot_v4.3-stable_linux.arm64 \
  --headless --main-pack three/megastructure/native.pck --quit-after 2 -- --wb-collide

# 用导出后的 pck 再渲染一次，确认出包与工程源码一致
DISPLAY=:99 /root/workspace/.godot-bin/Godot_v4.3-stable_linux.arm64 \
  --display-driver x11 --rendering-driver opengl3 --rendering-method gl_compatibility \
  --main-pack three/megastructure/native.pck --resolution 1280x720 --fixed-fps 4 \
  --write-movie /root/workspace/shots-mega-pck-v6/frame.png --quit-after 24
```

128 帧 @2fps 正好跑完 64s 全部分镜；`png-pixels` 的 `verdict: ok` 覆盖黑屏、
整屏纯色、单色画面与首末帧卡死。v4（巨构色彩分级）全分镜 `diff=2.69`；
24 帧快渲中工程源码与 `--main-pack` 出包完全一致（`verdict: ok`、`diff=40.764`、
末帧 luma 44.63 / std 37.03 / 81 色）。

第三人称验收（补摇杆之前，默认 `film=false`，所以快渲不走电影时间线）：

| 渲染 | 帧数 | 结果 |
| --- | --- | --- |
| `shots-mega-tp` 快渲 | 24 | `verdict: ok`、`diff=5.135`、末帧 luma 35.69 / std 34.19 / 122 色 |
| `shots-mega-tp-long` 长渲 + 注入拖动 | 64 | `verdict: ok`、`diff=35.154`、首帧 35.78 → 末帧 62.62 |
| `shots-mega-tp-toggle` 注入左下按钮点击 | 24 | `verdict: ok`、`diff=29.95`、末帧 45.54（切到电影镜头） |
| `shots-mega-pck-v6` `--main-pack` 出包 | 24 | 与 `shots-mega-tp` 逐帧指标完全一致（`diff=5.135`） |

小人剪影用中心下方水平亮度剖面确认（y≈0.58 处出现局部暗缺口）；长渲在 `t≈6s`
注入拖动后画面亮度由 36.0 变 64.1，说明 `yaw` 转向真的生效；注入点击让亮度
35.8 → 45.3，说明按钮切到电影分镜生效。热部署的 `megastructure.gd` 含
`var film: bool = false`，md5 与本地源码一致。
（以上为补摇杆之前的历史记录：当时不推摇杆小人也会自动朝 `yaw` 前进。）

MMO 操控 + 自动漫游验收（`shots-fix*`，32 帧 @4fps）：

| 渲染 | 结果 |
| --- | --- |
| `shots-fix-base` 不操作（自动漫游） | `verdict: ok`、`diff=4.754`，人物不再站死 |
| `shots-fix2-left` 摇杆推侧向（完整链路） | `verdict: ok`、`diff=5.395` |
| `shots-fix2-look` 右侧持续拖动（完整链路） | `verdict: ok`、`diff=35.892`、luma 37.51 → 65.51 |
| `shots-fix-pck` 导出 pck + 右侧拖动 | `verdict: ok`、`diff=29.155`，且日志出现 `swapped to live script swaps=2` |
| `shots-fix-pck-base` 导出 pck 无钩子 | `verdict: ok`、`diff=3.612`，内置脚本也有自动漫游 |

`frameDiff` 逐帧对比基线：摇杆侧向与自动前进的差异 `f0=2.136 → f31=7.009`
随时间累积，证明 `_stick_press`/`_apply_stick`/`_stick_drag` 链路确实接管了方向；
右侧拖动 `f0=6.084 → f31=36.839`，证明 `_stick_drag` 的 look 分支持续转动视角。

这里补过一次教训：最初把「不推摇杆就站定」当成 MMO 标准写进 `_step_player()`，
结果手机上人物完全不动；而当时的自检钩子直接给 `stick_l` 赋值、绕过了
`_input` → `_stick_press` 链路，所以没测出退化。现在钩子改成模拟真实调用
`_stick_press()` + `_stick_drag()`，并且**基线本身就是必须动的自动漫游**，
一旦人物站死，`png-pixels` 立刻判 `static` 失败。
（`look` 钩子还暴露过一个 `rel=0` 的写法错误：先把 `look_last` 加好再传进去，
等于没有位移；改为传「新位置」让 `_stick_drag` 内部算增量。）

Xvfb 下 xdotool 的鼠标事件到不了输入回调（无窗口管理器、Movie Maker 模式），
这是自检环境限制，不影响手机触摸。上一版（对称双摇杆）的 `shots-stick-*` 与
`shots-mmo-*` 验收记录均已作废。

碰撞验收（`--wb-collide`，工程源码与 `--main-pack` 导出的 pck 结果一致）：

```
[megastructure-collide] wall final=(-240.5436, 0, -59.13023) inside=0 past_wall=0
[megastructure-collide] body final=(-262.4489, 0, -105.1302) inside=0
```

从 `(14,0,-30)` 朝 −z 直冲无限墙跑 1200 步（等效 300s），从不进入任何阻挡矩形
（`inside=0`）、从不越过墙面（`past_wall=0`），最终沿墙滑到 x=−240.5、停在
z=−59.13（墙近侧 −60 + `PLAYER_R`）；从墙与裙房间空隙 `(0,0,-90)` 直冲主巨构，
同样 `inside=0`，停在 z=−105.13（裙房近侧 −106 + `PLAYER_R`）。
常规 32 帧渲染加了碰撞后指标不变（base `4.754` / left `5.395` / look `35.892`），
因为起点到墙有 102m、8 秒还走不到 —— 所以碰撞必须用这种数值自检覆盖，
光看截图测不出来。

混凝土纹理验收用同一机位的第 16 帧对比加纹理前（`shots-wall-base`）与
加纹理后（`shots-tex4-base`），除常规指标外额外统计「相邻像素高频能量」
（水平/垂直邻差均值，衡量表面细节而不是整体明暗）：

| 指标 | 加纹理前 | 加纹理后 |
| --- | --- | --- |
| 平均亮度 | 36.44 | 37.06 |
| 亮度标准差 | 34.95 | 35.39 |
| 建筑区高频能量 (y 180–620) | 2.581 | 2.805 |
| 全屏量化色数 | 116 | 131 |
| 首末帧 diff / verdict | 4.754 / ok | 5.992 / ok |

整体亮度几乎不变而建筑区高频能量 +8.7%、色数 +15，说明增加的是**表面细节**
而非把画面调亮/调暗。分区看逐像素差值（上 / 中 / 下三段）：
上段均值 +2.13 / 标准差 6.36，中段 +0.57 / 5.40，下段 +0.05 / 0.37 ——
变化集中在巨物所在的上半屏，地面、云海和小人剪影完全没被纹理污染。

调参过程作废过两版：第一版只有单一 6m 尺度的 `0.72+0.42*t.r`，
调制幅度仅 ±4%，远景被 mipmap 抹平，实际上只是整体提亮 8%；
第二版加 96m 宏尺度 + 26m 解析横缝（`fract(v_world.y/26)`），
均值压到 0.84 使整屏变暗（29.07）并反而降低高频能量（2.459），
且解析横缝与几何里每 26m 的凹廊横带重合、等于白加。
最终版改成均值保持 1.0 的对比度 + 更强的程序化模板缝 + 64m 宏尺度，
缝由纹理自带（`repeat_enable` 下每 16m 一道），不再与几何横带撞车。

MMO 操控与碰撞回归（纹理版，工程源码）：base `5.992` / left `6.202` /
look `36.127`，三套 `verdict: ok`，基线仍在动；
`--wb-collide` 结果与上一版逐字一致，说明只换了材质没动运动逻辑。
`--main-pack` 导出的 pck 再渲 24 帧无 shader 编译报错，`diff=4.705 / ok`，
并出现 `[megastructure-hot] swapped to live script`，热重载链路照常。

光照图烘焙验收用同一机位的第 16 帧对比烘焙前（`shots-tex4-base`）与
烘焙后（`shots-lm-final-base`）：

| 指标 | 烘焙前 | 烘焙后 |
| --- | --- | --- |
| 平均亮度 | 37.06 | 39.00 |
| 亮度标准差 | 35.39 | 35.39 |
| 建筑区高频能量 | 2.805 | 2.843 |
| 全屏量化色数 | 131 | 148 |
| 非黑像素占比 | 0.813 | 0.860 |
| 冷像素占比 (B−R>12) | 0.024 | 0.083 |
| 暖像素占比 (R−B>12) | 0.275 | 0.268 |

亮度结构（`lumaStd`）不变、平均亮度只 +1.94，说明**不是靠整体提亮或压暗**；
量化色数 +13%、非黑占比 +0.047、冷像素占比 3.5 倍，来自 `gi` 按
`lm.b·baked` 分配的冷青阴影 / 暖赭反弹，正好是烘焙间接光该带来的色相分离。
分区看逐像素差值（上 / 中 / 下）：上段 p5 −2.8 / p95 +8.4，
中段 +0.0 / +7.2，下段 +0.7 / +5.3 —— 阴影与反弹是局部的，不是整屏滤镜。

烘焙调参作废过几版：内置 `AO` 直接吃 XZ 光照图（整屏亮度 21.8）、
高度修正后仍 29.4、把 AO 做成 ALBEDO 强压暗（25.4）、
半径 2/5/11 texel 的宽范围 AO 把 430m 墙脚遮挡铺满墙面（31.6）。
最终把半径收到 1/2/4 texel（5.47m/texel → 5/11/22m 的贴地尺度），
并把烘焙量改成「均值保持的局部对比度 + 色彩溢出」，才有上面的指标。
`--wb-collide` 结果与纹理版逐字一致；烘焙只是 `_ready()` 里一次 CPU 预计算
（3762 个盒子的栅格化 + 786k 次 AO 采样 + 524k 次太阳步进），不进每帧循环。
烘焙版 MMO 自检 base `3.737` / left `7.011` / look `18.910`，三套 `verdict: ok`；
`--main-pack` pck 渲 24 帧 `5.032 / ok`，无 shader 编译报错，只发生一次冷启动 swap。

立面阴影 + 近场 CSM 验收用同一机位第 16 帧，对比 `shots-lm-final-base`
（只有 XZ 光照图、仍是 1400m CSM）与 `shots-fac-final-base`：

| 指标 | 之前 | 立面烘焙 + 近场 CSM |
| --- | --- | --- |
| 平均亮度 | 39.00 | 39.65 |
| 亮度标准差 | 35.39 | 39.86 |
| 上半屏高频能量 | 3.733 | 4.878 |
| 全屏量化色数 | 148 | 301 |
| 非黑像素占比 | 0.860 | 0.820 |
| 冷像素占比 (B−R>12) | 0.083 | 0.106 |
| 暖像素占比 (R−B>12) | 0.268 | 0.257 |

平均亮度只 +0.65，而亮度标准差 +12.6%、上半屏高频能量 +30%、量化色数翻倍，
说明多出来的是**阴影层次与轮廓细节**，不是把画面调亮或调对比度滤镜。
非黑占比小幅下降（阴影更实）、冷像素占比上升（`gi` 乘了 `fsun`），
符合逆光巨构该有的暗主体 + 亮轮廓。

A/B 拆开看：`shadow=1.0` 关掉立面图只留 CSM 收窄时色数 270、std 39.30，
加上立面烘焙才是 301 / 39.86，两者各自都有贡献。
`shadow_normal_bias` 试过 0.35（acne：高频 7.289、非黑 0.7485）、
0.80（6.401 / 0.8176）、2.0（6.057 / 0.8702），取 0.80。
三套操控自检 base `8.285` / left `11.163` / look `37.343` 全 `verdict: ok`，
`--wb-collide` 逐字不变；`--main-pack` pck 渲 24 帧 `9.614 / ok`、
无 shader 报错、只一次冷启动 swap。

一个自检环境陷阱：`three-watch.mjs` 每轮部署都会 bump 目录级 `__build`，
`boot.gd` 见到变化就 `_swap()` 重建整个 World（`t` 归零）。所以**跑 pck 渲染时
不要同时改工程文件**，否则一次渲染里出现 3 次 swap，首末帧几乎相同被判
`static`（实测 `diff=0.018`）；等 `__build` 稳定后重跑就是 `5.032 / ok`。

色彩分级用「亮部均值 (R−B) − 暗部均值 (R−B)」当冷暖分离度，并统计暖像素
（R−B>12）/ 冷像素（B−R>12）占比与饱和度，全分镜 11 帧抽样（v3 → v4）：

| 指标 | v3 | v4 |
| --- | --- | --- |
| 暖像素占比 | 0.029 | 0.188 |
| 冷像素占比 | 0.266 | 0.174 |
| 冷暖分离度 / 绝对值 | 6.50 / 7.69 | 18.21 / 20.99 |
| 平均饱和度 | 0.292 | 0.266 |

即暖色增加了 6 倍、冷暖分离度近 3 倍，而**饱和度反而略降**——靠色相分离而不是
把画面调鲜艳，符合低饱和的要求。`f_void` f8 亮部 R−B 由 −1.14 变 +37.97、
暖像素占比 0.0004 → 0.427（冷天顶 → 赭金地平线），`f_low` f40 仍保持 0.52 冷像素
与 −14.74 亮部 R−B（青蓝钢灰的阴影巨物），分镜之间色温也在对冲。
全屏量化色数继续上升（f24 668→732、f32 679→746、f80 720→803、f96 539→711）。

云海打磨前后用同一套下半屏（云海/地平线）区域统计对比，确认是「更有层次」而非
单纯变亮（括号内为 v2 → v3）：

| 分镜 / 抽样帧 | 下半屏亮度方差 | 下半屏量化色数 |
| --- | --- | --- |
| `f_void` f8 / f16 | 19.81 / 19.86 → 25.32 / 26.50 | 270 / 279 → 219 / 262 |
| `f_low` f40 / f48 | 17.67 / 17.77 → 17.73 / 17.85 | 194 / 167 → 297 / 257 |
| `f_arc` f80 | 16.47 → 28.53 | 559 → 616 |
| `f_away` f120 | 22.02 → 27.41 | 332 → 398 |

`f_void` 下半屏亮部占比 0.049 → 0.139（向阳云顶被点亮）；`f_scale` f24/f32
下半屏从近黑 7.53 / 10.89 提到 20.89 / 20.67，云海底色不再是一块死黑，
同时中心区域背景略变柔（std 12.15 → 9.41），小人剪影反而更清楚。
全屏量化色数在多数分镜上升（f24 516→668、f32 579→679、f80 669→720、
f120 429→481）。高度雾仍保持 `fog_height=8` / `fog_height_density=0.0022`：
试过抬到 14 / 26，画面指标几乎不变，就没有引入无谓的参数改动。

`native.pck` 55440B、md5 `9e4082aa58c6b2c69be8465564ce2880`（含修好冷启动的 `boot.gdc`
与 MMO 操控 + 自动漫游 + 碰撞 + 混凝土纹理 + 光照图烘焙 + 立面阴影烘焙 +
近场 CSM + CC0 二游 VRM 角色加载 + 卡通渲染管线（MToon 赛璐璐分级 / 法线图 /
定向冷暖边缘光 / 彩色逐 UV 宽度描边 / 硬质件高光）+ AnimationTree 动画状态机 +
程序化人形回落版内置脚本），与 `18082/megastructure/native.pck` 一致；
`18082/megastructure/megastructure.gd` 与本地源码 md5
`db2b13b7afca8c0bf70f276ec330c039` 一致；
`18082/megastructure/walker.glb` 9,080,932B、md5
`48e43afd4635731d736202f576cd223c`，与 `buildWalker()` 复现结果一致
（比上一版大是因为补进了 8 张法线图与 4 张描边宽度图）。
`three-watch.mjs` 会在源码/导出变化后自动部署并 bump `__build`，所以这次角色改动
在手机上也会热重载生效（纹理与两张光照图是运行时生成的，pck 体积变化只来自 GDScript 代码
（含 shader 字符串与生成代码），不含任何贴图资源；`walker.glb` 由 `build.mjs`
部署到同一目录，运行时 HTTP 拉取，既不进 pck 也不进仓库）。

extends Node3D
"""巨构 · 绝对尺度 —— 原创可交互巨构世界（Godot 4.3 程序化生成）。

视觉公式来自「巨构」这一美学类型本身，不复制任何具体作品：
  超尺度混凝土巨物 × 1.8m 的尺度标尺 × 云海荒原 = 尺度震撼；
  不讲故事、刻意留白、文明离场后的空旷；裸混凝土 + 赭金逆光 + 青蓝阴影 + 低饱和；
  默认第三人称跟随那个 1.8m 的人极慢行走（MMO 式：左下摇杆移动、右侧拖动转视角），
  电影分镜可切换。

纯 GDScript 生成，无外部资源：一个 MultiMesh 承载全部混凝土体块/窗格/柱列，
另一组承载云板与巨环；角色运行时 HTTP 拉部署目录的 CC0 二游 VRM/VRMA/MToon 合成 GLB，用 AnimationTree
状态机按实测速度切 idle/walk/run 并匹配步频，按 27 组 VRM/MToon 参数重建三段赛璐璐
漫反射、参数化/matcap 边缘光、头发高光与反面外扩描边，离线回落原语关节层级（含软接触阴影）；
全屏 canvas shader 做体积光晕、暗角、颗粒与淡入淡出。
复用 walking-block 原生版的 _emit/_mat/POST_GLSL 与电影分镜骨架。
"""

# ------------------------------------------------------------------ 尺度与配色
const BODY_W := 900.0          # 主巨构：宽到足以成为地貌
const BODY_H := 430.0
const BODY_D := 170.0
const BODY_Z := -260.0         # 巨构中心 z，正面朝 +z
const SEG := 7
const SEG_W := BODY_W / float(SEG)

# 巨构式冷暖对冲：天顶/荒原/阴影压向冷青钢灰，地平线/云海/大气雾/裸混凝土
# 与强侧光推向赭金琥珀。整体仍是低饱和，但色相必须分明，不能糊成一块青灰。
const ZENITH := Color(0.038, 0.068, 0.105)
const HORIZON := Color(0.300, 0.240, 0.195)
const GROUND_COL := Color(0.062, 0.078, 0.088)
const MIST := Color(0.300, 0.275, 0.245)
const FOG_COLOR := Color(0.225, 0.212, 0.202)
const HEMI_SKY := Color(0.56, 0.68, 0.84)
const KEY_COLOR := Color(1.0, 0.76, 0.48)
const CONCRETE := Color(0.45, 0.415, 0.365)

const DURATION := 64.0
const TAU := PI * 2.0
const WALK_SPEED := 1.6           # 1.8m 的小人每秒只走不到一个身高，巨物才显得巨大
const CAM_MIN := 4.0
const CAM_MAX := 60.0
# MMO 式操控：左下固定摇杆移动 + 右半屏自由拖动即时转视角。
# 参数沿用 three/unsung-vale/native/unsung_vale.gd 与 shared/godot/web_fps_touch_base.gd
const STICK_R := 84.0             # 固定摇杆半径（像素）
const STICK_DEAD := 0.12          # 死区，避免手指静置时漂移
const STICK_ZONE := 0.4           # 屏幕左侧 40% 归属移动摇杆（模板同值）
const LOOK_SENS := 0.005          # 右拖动 rad/像素，模板同值
const LOOK_PITCH := 0.004
const PLAYER_R := 0.8             # 小人贴地碰撞半径（1.8m 高、肩宽 0.45m）
# 角色用现成的人物 GLB：与 boot.gd 同一个本地服务目录，运行时 HTTP 拉字节后
# 交给 GLTFDocument 解析（设备内嵌的就是完整 Godot，gltf 模块在）。pck 不放二进制，
# 拉不到就退回程序化人形，离线照样能玩。
const CHAR_URL := "http://127.0.0.1:18082/megastructure/walker.glb"
const CHAR_SCALE := 1.106         # CC0 VRM 绑定高 1.627m，缩放到 1.8m 尺度标尺
const CHAR_FACING := PI          # VRM 0.x 正面 −z，转 PI 对齐 figure_root 的 +z 前方
# 动画状态机：idle / walk / run 三段 CC0 VRMA 片段，按**实测位移速度**切换并交叉淡入。
# 片段名义速度用来把步频对齐移动速度，避免原地滑步；推满摇杆会加速到 run 的名义速度。
const ANIM_STATES := ["idle", "walk", "run"]
const ANIM_BLEND := 0.22          # 状态间 xfade 秒数
const IDLE_SPEED := 0.12          # 低于它就是站定（含撞墙顶住）
const RUN_SPEED := 2.1            # 高于它切 run
const WALK_NOMINAL := 1.6         # walk 片段名义速度 m/s = WALK_SPEED
const RUN_NOMINAL := 2.9          # run 片段名义速度 m/s

# 光照图烘焙：把全场静态体块栅格化成 XZ 高度场，再一次性算出天空可见度(AO)
# 与太阳可见度(接触阴影/反弹)，存进一张运行时生成的 RGBA 光照图。
const BAKE_N := 256
const BAKE_EXT := 700.0          # 覆盖 x/z ∈ [−700, 700]，约 5.47m 一个 texel
const BAKE_H := 512.0            # R 通道高度场归一化上限
const SUN_DIR := Vector3(0.857, 0.299, -0.419)  # 指向强侧光，与 key.position 一致

# 只画左下固定摇杆：右半屏保持干净，MMO 里靠自由滑动转视角而不是第二个摇杆
class JoystickLayer extends Control:
	const R := 84.0
	var base := Vector2.ZERO
	var knob := Vector2.ZERO
	var active := false

	func _draw() -> void:
		if base == Vector2.ZERO:
			return
		var col := Color(0.88, 0.92, 0.96, 0.42 if active else 0.16)
		draw_arc(base, R, 0.0, PI * 2.0, 48, col, 3.0 if active else 2.0, true)
		draw_circle(base, 3.0, col)
		draw_circle(base + knob * R, R * 0.42, Color(0.95, 0.72, 0.42, 0.34))
		draw_arc(base + knob * R, R * 0.42, 0.0, PI * 2.0, 32, Color(0.95, 0.72, 0.42, 0.5), 2.0, true)

var cam: Camera3D
var hud: Label
var shot_btn: Button
var post_mat: ShaderMaterial
var halos: Array = []
var t: float = 0.0
var walking: bool = true
var film: bool = false            # 默认第三人称；电影分镜由左下按钮切换
var shot_name: String = ""
var yaw: float = PI              # 朝向：PI 表示朝向 −z 的巨构
var pitch: float = 0.18          # 第三人称相机仰角
var dist: float = 9.0            # 相机跟在小人身后的距离
var figure_pos: Vector3
var figure_halo: Dictionary
var touches: Dictionary = {}
var drag_amount: float = 0.0
# 左下固定摇杆 + 右半屏自由拖动；id 为触摸 index，鼠标用 -1
var sticks: JoystickLayer
var stick_l: Vector2 = Vector2.ZERO
var stick_l_id: int = -2
var look_id: int = -2
var look_last: Vector2
var face_yaw: float = PI          # 人物朝向，与相机 yaw 分离（MMO 标准）
var stick_vp: Vector2 = Vector2.ZERO
var look_auto: float = 0.0        # 自检：模拟右侧持续拖动的像素/秒
var anim_stage: int = 0           # 自检：按阶段驱动输入链路，验收动画状态机转移
var anim_frames: int = 0
var toon_check: bool = false       # 自检：打印 MToon 渲染链实际生效的表面/描边数
var toon_reported: bool = false
var toon_frames: int = 0          # frame 每秒会被 fps 统计清零，自检用自己的计数
var blockers: Array = []          # 贴地实心体的 x/z 矩形，挡住小人别穿墙
var frame: int = 0
var fps_t0: int = 0
var fps: float = 0.0
# 角色模型：Node3D 关节层级（pck 只放 GDScript，几何全是运行时原语）
var figure_root: Node3D          # 位置 = figure_pos，y 旋转 = face_yaw
var figure_body: Node3D          # 上半身起伏 / 前倾 / 侧摆
var figure_head: Node3D
var figure_hip: Array = []       # 左右髋 pivot
var figure_knee: Array = []      # 左右膝 pivot
var figure_arm: Array = []       # 左右肩 pivot
var figure_elbow: Array = []     # 左右肘 pivot
var char_ap: AnimationPlayer     # GLB 角色的 idle / walk / run 片段
var char_tree: AnimationTree     # 真正的动画状态机（AnimationNodeStateMachine + TimeScale）
var char_playback: AnimationNodeStateMachinePlayback
var char_state: String = "idle"  # 当前状态，自检日志可读
var move_speed: float = 0.0      # 实测位移速度 m/s：状态机与步频都读它
var cloud_mm: MultiMesh
var cloud_items: Array = []

# ------------------------------------------------------------------- 工具
func _mat(c: Color, rough: float = 0.85, metal: float = 0.0, colors: bool = false) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.albedo_color = c
	m.roughness = rough
	m.metallic = metal
	if colors:
		m.vertex_color_use_as_albedo = true
	return m

func _item(p: Vector3, s: Vector3, c: Color, q: Quaternion = Quaternion.IDENTITY) -> Dictionary:
	return {"p": p, "s": s, "c": c, "q": q}

func _emit(parent: Node, items: Array, mesh: Mesh, mat: Material) -> MultiMesh:
	if items.is_empty():
		return null
	var mm := MultiMeshInstance3D.new()
	var multi := MultiMesh.new()
	multi.mesh = mesh
	multi.transform_format = MultiMesh.TRANSFORM_3D
	multi.use_colors = true          # 必须早于 instance_count，否则 Godot 报错
	multi.instance_count = items.size()
	mm.multimesh = multi
	mm.material_override = mat
	parent.add_child(mm)
	# 建筑用烘焙材质：顺手收下世界空间 AABB，_ready() 统一栅格化进光照图
	if mat == concrete_mat:
		for it in items:
			bake_boxes.append({"p": it.p, "s": it.s, "q": it.q})
	for i in range(items.size()):
		var it: Dictionary = items[i]
		multi.set_instance_transform(i, Transform3D(Basis(it.q).scaled(it.s), it.p))
		multi.set_instance_color(i, it.c)
	return multi

func _unit_box() -> BoxMesh:
	var b := BoxMesh.new()
	b.size = Vector3.ONE
	return b

func _ease3(k: float) -> float:
	var v := clampf(k, 0.0, 1.0)
	return v * v * (3.0 - 2.0 * v)

func _lerp3(a: Vector3, b: Vector3, k: float) -> Vector3:
	return a.lerp(b, k)

# ------------------------------------------------------------------ 天光 / 雾
func _world() -> void:
	var sky := Sky.new()
	var pm := ProceduralSkyMaterial.new()
	pm.sky_top_color = ZENITH
	pm.sky_horizon_color = HORIZON
	pm.ground_horizon_color = MIST
	pm.ground_bottom_color = Color(0.055, 0.065, 0.072)
	sky.sky_material = pm

	var env := Environment.new()
	env.background_mode = Environment.BG_SKY
	env.sky = sky
	env.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	env.ambient_light_color = HEMI_SKY
	env.ambient_light_energy = 0.95
	env.fog_enabled = true
	env.fog_mode = Environment.FOG_MODE_EXPONENTIAL
	env.fog_light_color = FOG_COLOR
	env.fog_density = 0.00105
	env.fog_sky_affect = 0.28
	env.fog_height = 8.0            # 贴地雾，让巨构底部融进云海
	env.fog_height_density = 0.0022
	env.glow_enabled = true
	env.glow_intensity = 0.48
	env.glow_bloom = 0.20
	env.glow_hdr_threshold = 0.80
	env.glow_blend_mode = Environment.GLOW_BLEND_MODE_SCREEN
	env.tonemap_mode = Environment.TONE_MAPPER_ACES
	env.tonemap_exposure = 1.0
	env.adjustment_enabled = true
	env.adjustment_contrast = 1.06
	env.adjustment_saturation = 0.94   # 仍属低饱和，但让赭金与青蓝读得出来
	var we := WorldEnvironment.new()
	we.environment = env
	add_child(we)

	# 强侧光 / 逆光：巨构的尺度靠长阴影与边缘光读出来
	var key := DirectionalLight3D.new()
	key.light_color = KEY_COLOR
	key.light_energy = 1.55
	key.position = Vector3(0.86, 0.30, -0.42).normalized() * 900.0
	key.shadow_enabled = true
	# 手机上的大尺度场景不能让一盏 4-split CSM 从 0.16m 的小人一路管到 2600m 的墙：
	# 1400m 范围、split 0.1/0.2/0.5 会把 4096² atlas 摊薄到几十 cm/texel，
	# 再叠默认 2m 的 normal_bias，立面上就是 acne 与脱离的接触阴影。
	# 所以实时阴影只管近场（小人 / 车 / 脚下的地），远场巨构阴影交给烘焙立面图。
	key.directional_shadow_max_distance = 90.0
	key.directional_shadow_mode = DirectionalLight3D.SHADOW_PARALLEL_4_SPLITS
	key.directional_shadow_split_1 = 0.25
	key.directional_shadow_split_2 = 0.50
	key.directional_shadow_split_3 = 0.75
	key.shadow_normal_bias = 0.80
	key.shadow_bias = 0.05
	key.shadow_blur = 2.0
	add_child(key)
	key.look_at(Vector3(0, 120, BODY_Z))

# ------------------------------------------------------------------ 荒原 / 云海
# 三层云带：远处被指数雾吃成一条连续地平线，中景是主要团絮体积，近景稀疏大团做前景遮挡。
# 留出 z ∈ (-480, 260) 的舞台，避免云板穿过主巨构底面或糊住贴地机位。
const CLOUD_BANDS := [
	{"z0": -2800.0, "z1": -1500.0, "n": 96, "w0": 160.0, "w1": 520.0,
		"y0": 8.0, "y1": 30.0, "lobes": 3, "air": 0.80},
	{"z0": -1500.0, "z1": -480.0, "n": 84, "w0": 110.0, "w1": 380.0,
		"y0": 14.0, "y1": 72.0, "lobes": 4, "air": 0.40},
	{"z0": 260.0, "z1": 1400.0, "n": 36, "w0": 180.0, "w1": 520.0,
		"y0": 20.0, "y1": 100.0, "lobes": 5, "air": 0.15},
]

func _ground() -> void:
	var root := Node3D.new()
	root.name = "Terrain"
	add_child(root)
	var mi := MeshInstance3D.new()
	var bm := BoxMesh.new()
	bm.size = Vector3(6000, 4, 6000)
	mi.mesh = bm
	mi.material_override = _ground_mat()
	mi.position = Vector3(0, -2.1, -600)
	root.add_child(mi)

	var rng := RandomNumberGenerator.new()
	rng.seed = 20261226
	var clouds: Array = []
	for band in CLOUD_BANDS:
		var b: Dictionary = band
		for i in range(int(b.n)):
			var x := rng.randf_range(-2600.0, 2600.0)
			var z := rng.randf_range(float(b.z0), float(b.z1))
			var w := rng.randf_range(float(b.w0), float(b.w1))
			var d := w * rng.randf_range(0.28, 0.82)
			var y := rng.randf_range(float(b.y0), float(b.y1))
			var h := rng.randf_range(2.2, 6.5)
			# 空气透视：远带趋近地平线色，近带保持 MIST 的冷灰
			var base := MIST.lerp(FOG_COLOR, rng.randf_range(0.12, 0.62))
			base = base.lerp(HORIZON, float(b.air) * 0.38)
			var lift_span := float(b.y1) - float(b.y0) + 1.0
			for j in range(int(b.lobes)):
				# 每朵云由数个重叠 lobe 组成，边缘错开、旋转，避免硬边矩形读成板子
				var a := TAU * (float(j) / float(b.lobes)) + rng.randf_range(-0.45, 0.45)
				var r := rng.randf_range(0.16, 0.64)
				var lx := x + cos(a) * w * 0.5 * r
				var lz := z + sin(a) * d * 0.5 * r
				# 主巨构底面足迹内不放云，免得云板穿过混凝土
				if absf(lx) < 500.0 and lz > -360.0 and lz < -160.0:
					continue
				var ly := y + (1.0 - r) * h * 0.7 + rng.randf_range(-1.4, 1.4)
				var lw := w * rng.randf_range(0.34, 0.66) * (0.72 + 0.46 * (1.0 - r))
				var ld := d * rng.randf_range(0.36, 0.74)
				var lh := h * rng.randf_range(0.75, 1.7)
				var lift := clampf((ly - float(b.y0)) / lift_span, 0.0, 1.0)
				var sunward := clampf((lx - x) / (w * 0.5) * 0.5 + 0.5, 0.0, 1.0)
				var shade := rng.randf_range(0.70, 0.90) + lift * 0.18 + sunward * 0.10
				var c := base * shade
				# 顶部向阳面偏暖，逆光下把团絮的层次读出来
				c = c.lerp(KEY_COLOR * 0.55, lift * sunward * 0.26)
				var it := _item(Vector3(lx, ly, lz), Vector3(lw, lh, ld), c,
					Quaternion(Vector3.UP, rng.randf_range(-0.30, 0.30)))
				it["ph"] = rng.randf_range(0.0, TAU)
				clouds.append(it)
	cloud_items = clouds
	cloud_mm = _emit(root, clouds, _unit_box(), _mat(Color.WHITE, 1.0, 0.0, true))

# 云海只做极慢漂移与起伏，周期数百秒；比镜头推进慢一个量级，才显得巨大而静止
func _pose_clouds() -> void:
	if cloud_mm == null:
		return
	for i in range(cloud_items.size()):
		var it: Dictionary = cloud_items[i]
		var ph: float = it.ph
		var p: Vector3 = it.p
		p.x += 14.0 * sin(t * 0.019 + ph)
		p.z += 9.0 * sin(t * 0.013 + ph * 1.7)
		p.y += 2.2 * sin(t * 0.027 + ph * 2.3)
		cloud_mm.set_instance_transform(i, Transform3D(Basis(it.q).scaled(it.s), p))

# ------------------------------------------------------------------ 主巨构
func _megastructure() -> void:
	var root := Node3D.new()
	root.name = "Megastructure"
	add_child(root)
	var items: Array = []
	var rng := RandomNumberGenerator.new()
	rng.seed = 7731
	var front := BODY_Z + BODY_D * 0.5

	for s in range(SEG):
		var cx := -BODY_W * 0.5 + (float(s) + 0.5) * SEG_W
		# 中段高、两端低：巨构读作「山」而不是「楼」
		var hh := BODY_H * (0.52 + 0.48 * sin(PI * (float(s) + 0.5) / float(SEG)))
		var shade := rng.randf_range(0.82, 1.08)
		var base := CONCRETE * shade
		items.append(_item(Vector3(cx, hh * 0.5, BODY_Z),
			Vector3(SEG_W - 2.0, hh, BODY_D), base))
		# 退台：逐级收窄的冠部，制造不可能的工程尺度
		for k in range(3):
			var ky := hh + (float(k) + 0.5) * 11.0
			var kw := SEG_W * (0.78 - float(k) * 0.20)
			var kd := BODY_D * (0.80 - float(k) * 0.16)
			items.append(_item(Vector3(cx, ky, BODY_Z),
				Vector3(kw, 11.0, kd), base * (0.90 + 0.04 * float(k))))
		# 竖向肋：把 430m 高的立面切成能被人眼度量的重复单元
		var ribs := 18
		for r in range(ribs):
			var rx := cx - SEG_W * 0.5 + (float(r) + 0.5) * SEG_W / float(ribs)
			items.append(_item(Vector3(rx, hh * 0.5, front + 1.2),
				Vector3(2.6, hh, 5.0), base * 0.80))
		# 凹廊横带：每 26m 一道水平阴影缝
		var bands := int(hh / 26.0)
		for b in range(1, bands):
			items.append(_item(Vector3(cx, float(b) * 26.0, front + 2.0),
				Vector3(SEG_W, 2.2, 4.0), base * 0.55))
		# 窗格矩阵：绝大多数是暗洞，极少数还亮着（文明刚离场）
		var cols := 22
		var rows := int(hh / 16.0)
		for c in range(cols):
			for r in range(rows):
				var wx := cx - SEG_W * 0.5 + (float(c) + 0.5) * SEG_W / float(cols)
				var wy := 9.0 + float(r) * 16.0
				if wy > hh - 8.0:
					continue
				var u := rng.randf()
				var col := Color(0.035, 0.045, 0.055)
				if u > 0.985:
					col = Color(1.40, 0.78, 0.36)   # 暖窗，靠 glow 出光晕
				elif u > 0.94:
					col = Color(0.085, 0.095, 0.105)
				items.append(_item(Vector3(wx, wy, front + 1.5),
					Vector3(SEG_W / float(cols) * 0.42, 6.4, 1.2), col))
		# 段间伸缩缝：垂直的暗槽
		items.append(_item(Vector3(cx + SEG_W * 0.5, hh * 0.5, front + 1.0),
			Vector3(3.2, hh, 3.0), Color(0.055, 0.062, 0.068)))

	# 底部裙房与扶壁：把巨构压进荒原，避免「悬浮的盒子」
	for s in range(SEG):
		var cx := -BODY_W * 0.5 + (float(s) + 0.5) * SEG_W
		items.append(_item(Vector3(cx, 4.0, front + 34.0),
			Vector3(SEG_W * 0.92, 8.0, 70.0), CONCRETE * 0.72))
		for k in range(4):
			var bx := cx - SEG_W * 0.5 + (float(k) + 0.5) * SEG_W / 4.0
			items.append(_item(Vector3(bx, 24.0, front + 12.0),
				Vector3(9.0, 48.0, 24.0), CONCRETE * 0.66))
	_emit(root, items, _unit_box(), _concrete_mat())

# ------------------------------------------------------------------ 巨环（巨大沉默物体）
func _arc() -> void:
	var root := Node3D.new()
	root.name = "Arc"
	add_child(root)
	var items: Array = []
	var center := Vector3(220.0, -190.0, -1750.0)
	var radius := 980.0
	var n := 72
	# 只留上半段弧线，环心落在画面外，人眼自己补出不可能的尺度
	for i in range(n):
		var a := PI * (0.12 + 0.76 * float(i) / float(n - 1))
		var p := center + Vector3(cos(a) * radius, sin(a) * radius, 0)
		var tangent := Vector3(-sin(a), cos(a), 0)
		var q := Quaternion(Vector3.FORWARD, atan2(tangent.y, tangent.x))
		var c := Color(0.19, 0.215, 0.240).lerp(Color(0.44, 0.365, 0.285), float(i) / float(n))
		items.append(_item(p, Vector3(radius * PI * 0.76 / float(n) * 1.06, 26.0, 42.0), c, q))
		# 内侧细肋，读得出构造而不是一根光带
		if i % 3 == 0:
			items.append(_item(p + Vector3(-cos(a), -sin(a), 0) * 30.0,
				Vector3(4.0, 74.0, 46.0), Color(0.13, 0.15, 0.16), q))
	_emit(root, items, _unit_box(), _concrete_mat())

# ------------------------------------------------------------------ 无限墙与柱列
func _wall() -> void:
	var root := Node3D.new()
	root.name = "Wall"
	add_child(root)
	var items: Array = []
	items.append(_item(Vector3(0, 13.0, -70.0), Vector3(2600, 26.0, 14.0), CONCRETE * 0.70))
	for i in range(72):
		var x := -1300.0 + float(i) * 36.0
		items.append(_item(Vector3(x, 16.0, -70.0), Vector3(7.0, 32.0, 20.0), CONCRETE * 0.86))
		# 柱顶灯：远处一串极小光点，也是尺度标尺
		if i % 6 == 0:
			items.append(_item(Vector3(x, 33.5, -70.0), Vector3(2.2, 1.6, 2.2),
				Color(1.1, 0.72, 0.38)))
	_emit(root, items, _unit_box(), _concrete_mat())

# ------------------------------------------------------------------ 尺度标尺：一个人
# 角色模型不引入 glb/贴图：低分段的圆柱/球/立方原语在 _ready() 里生成一次，实例共享网格。
# Node3D 关节层级（髋→膝、肩→肘）让四肢绕关节转，而不是像旧版那样整块方块绕中心摆。
func _char_meshes() -> Dictionary:
	var cyl := CylinderMesh.new()
	cyl.top_radius = 0.5
	cyl.bottom_radius = 0.5
	cyl.height = 1.0
	cyl.radial_segments = 8
	cyl.rings = 1
	var sph := SphereMesh.new()
	sph.radius = 0.5
	sph.radial_segments = 10
	sph.rings = 6
	return {"cyl": cyl, "sph": sph, "box": _unit_box()}

func _part(parent: Node, mesh: Mesh, mat: Material, p: Vector3, s: Vector3) -> MeshInstance3D:
	var mi := MeshInstance3D.new()
	mi.mesh = mesh
	mi.material_override = mat
	mi.position = p
	mi.scale = s
	parent.add_child(mi)
	return mi

func _pivot(parent: Node, p: Vector3) -> Node3D:
	var n := Node3D.new()
	n.position = p
	parent.add_child(n)
	return n

func _char_mat(c: Color, rim: float = 0.0) -> StandardMaterial3D:
	var m := _mat(c, 0.88)
	if rim > 0.0:
		m.rim_enabled = true
		m.rim = rim
		m.rim_tint = 0.6
	return m

# 贴地软接触阴影：程序生成径向 alpha，避免 near-field CSM 的 normal_bias 把 1.8m 小人的影子推开
func _contact_shadow_mat() -> StandardMaterial3D:
	const N := 64
	var img := Image.create(N, N, false, Image.FORMAT_RGBA8)
	for y in range(N):
		for x in range(N):
			var d := Vector2(float(x) + 0.5, float(y) + 0.5) / float(N) * 2.0 - Vector2.ONE
			var a: float = pow(clampf(1.0 - d.length(), 0.0, 1.0), 1.7)
			img.set_pixel(x, y, Color(0.02, 0.025, 0.032, a * 0.55))
	var m := StandardMaterial3D.new()
	m.albedo_texture = ImageTexture.create_from_image(img)
	m.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	m.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	m.cull_mode = BaseMaterial3D.CULL_DISABLED
	return m

func _figure() -> void:
	var root := Node3D.new()
	root.name = "Figure"
	add_child(root)
	var p := Vector3(14.0, 0.0, 42.0)
	figure_pos = p
	var mm := _char_meshes()
	var cyl: Mesh = mm.cyl
	var sph: Mesh = mm.sph
	var box: Mesh = mm.box
	# 巨构的冷暗基调 + 一点赭金边缘光：1.8m 的剪影在云海前要读得出轮廓与装备
	var coat := _char_mat(Color(0.058, 0.070, 0.086), 0.30)
	var cloth := _char_mat(Color(0.040, 0.048, 0.060), 0.18)
	var skin := _char_mat(Color(0.46, 0.36, 0.29), 0.22)
	var pack := _char_mat(Color(0.145, 0.125, 0.105), 0.24)
	var trim := _char_mat(Color(0.56, 0.37, 0.20), 0.20)
	var boot := _char_mat(Color(0.028, 0.032, 0.040), 0.12)

	figure_root = Node3D.new()
	figure_root.position = p
	figure_root.rotation.y = face_yaw
	root.add_child(figure_root)

	var plane := PlaneMesh.new()
	plane.size = Vector2.ONE
	var blob := _part(figure_root, plane, _contact_shadow_mat(), Vector3(0, 0.02, 0), Vector3(1.4, 0.9, 1.0))
	blob.rotation.x = -PI * 0.5
	blob.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF

	figure_body = _pivot(figure_root, Vector3.ZERO)
	_part(figure_body, cyl, coat, Vector3(0, 1.20, 0), Vector3(0.40, 0.56, 0.25))   # 胸廓
	_part(figure_body, sph, coat, Vector3(0, 1.44, 0), Vector3(0.42, 0.20, 0.27))   # 肩线
	_part(figure_body, cyl, cloth, Vector3(0, 1.05, 0), Vector3(0.30, 0.30, 0.22))  # 腰
	_part(figure_body, sph, cloth, Vector3(0, 0.94, 0), Vector3(0.34, 0.22, 0.24))  # 胯
	# 背包 / 肩带 / 领口：第三人称看到的是背面，赭金小色块把「人」从方块堆里分出来
	_part(figure_body, box, pack, Vector3(0, 1.22, -0.19), Vector3(0.34, 0.44, 0.18))
	_part(figure_body, box, trim, Vector3(-0.14, 1.40, 0.10), Vector3(0.06, 0.30, 0.03))
	_part(figure_body, box, trim, Vector3(0.14, 1.40, 0.10), Vector3(0.06, 0.30, 0.03))
	_part(figure_body, sph, trim, Vector3(0, 1.50, 0.02), Vector3(0.30, 0.10, 0.26))

	figure_head = _pivot(figure_body, Vector3(0, 1.63, 0))
	_part(figure_head, sph, skin, Vector3.ZERO, Vector3(0.22, 0.26, 0.22))
	_part(figure_head, sph, boot, Vector3(0, 0.09, -0.02), Vector3(0.24, 0.16, 0.24))
	_part(figure_head, box, boot, Vector3(0, -0.01, 0.115), Vector3(0.13, 0.045, 0.03))

	for k in range(2):
		var sx := -1.0 if k == 0 else 1.0
		var arm := _pivot(figure_body, Vector3(sx * 0.235, 1.43, 0))
		figure_arm.append(arm)
		_part(arm, sph, coat, Vector3.ZERO, Vector3(0.17, 0.17, 0.17))
		_part(arm, cyl, coat, Vector3(0, -0.19, 0), Vector3(0.14, 0.38, 0.14))
		var elbow := _pivot(arm, Vector3(0, -0.38, 0))
		figure_elbow.append(elbow)
		_part(elbow, sph, coat, Vector3.ZERO, Vector3(0.13, 0.13, 0.13))
		_part(elbow, cyl, cloth, Vector3(0, -0.16, 0), Vector3(0.12, 0.32, 0.12))
		_part(elbow, sph, skin, Vector3(0, -0.33, 0), Vector3(0.11, 0.12, 0.11))
		var hip := _pivot(figure_body, Vector3(sx * 0.105, 0.90, 0))
		figure_hip.append(hip)
		_part(hip, cyl, cloth, Vector3(0, -0.22, 0), Vector3(0.17, 0.46, 0.18))
		_part(hip, box, coat, Vector3(0, -0.16, -0.10), Vector3(0.20, 0.42, 0.06))   # 大衣后摆
		var knee := _pivot(hip, Vector3(0, -0.45, 0))
		figure_knee.append(knee)
		_part(knee, sph, cloth, Vector3.ZERO, Vector3(0.17, 0.17, 0.17))
		_part(knee, cyl, cloth, Vector3(0, -0.20, 0), Vector3(0.14, 0.40, 0.15))
		_part(knee, box, boot, Vector3(0, -0.40, 0.045), Vector3(0.18, 0.13, 0.30))

	# 那辆同样渺小的车仍在原位，_build_blockers() 里的矩形与它对应
	var car := _pivot(root, Vector3(34.0, 0.0, 48.0))
	_part(car, box, _char_mat(Color(0.055, 0.062, 0.070)), Vector3(0, 0.75, 0), Vector3(4.2, 1.5, 1.9))
	_load_character()

# ------------------------------------------------- 二游角色的 MToon 风格渲染链
# VRM/MToon 是 VRoid / 二游角色的行业材质：分段漫反射 + shade 色 + 球面 matcap /
# 参数化边缘光 + 头发高光 + 反面外扩描边。GLTFDocument 不认 VRM 扩展，staging 把 27 组
# MToon 参数写进 GLB 的 asset.extras.wb_mtoon，这里按材质名把 StandardMaterial3D
# 换成自定义 spatial shader，并复制一份反面外扩的描边 pass（蒙皮由引擎自动注入）。
const MTOON_GLSL := "uniform sampler2D u_albedo : source_color, filter_linear_mipmap, repeat_enable;\n" \
	+ "uniform sampler2D u_matcap : source_color, filter_linear, repeat_disable;\n" \
	+ "uniform sampler2D u_spe : source_color, filter_linear, repeat_enable;\n" \
	+ "uniform sampler2D u_normal_tex : hint_normal, filter_linear_mipmap, repeat_enable;\n" \
	+ "uniform vec4 u_color : source_color;\n" \
	+ "uniform vec3 u_shade : source_color;\n" \
	+ "uniform vec3 u_sun;\n" \
	+ "uniform vec3 u_rim_warm : source_color;\n" \
	+ "uniform vec3 u_rim_cool : source_color;\n" \
	+ "uniform vec3 u_char_fwd;\n" \
	+ "uniform float u_shift;\n" \
	+ "uniform float u_toony;\n" \
	+ "uniform float u_grade;\n" \
	+ "uniform float u_indirect;\n" \
	+ "uniform float u_cutoff;\n" \
	+ "uniform float u_alpha_mode;\n" \
	+ "uniform float u_bands;\n" \
	+ "uniform float u_rim_pow;\n" \
	+ "uniform vec3 u_rim_color : source_color;\n" \
	+ "uniform float u_rim_lift;\n" \
	+ "uniform float u_rim_gain;\n" \
	+ "uniform float u_has_matcap;\n" \
	+ "uniform float u_has_spe;\n" \
	+ "uniform float u_has_normal;\n" \
	+ "uniform float u_hair;\n" \
	+ "uniform float u_eye;\n" \
	+ "uniform float u_metal;\n" \
	+ "uniform float u_spec_gain;\n" \
	+ "void fragment() {\n" \
	+ "  vec4 base = texture(u_albedo, UV) * u_color;\n" \
	+ "  float a = base.a;\n" \
	+ "  if (u_alpha_mode > 1.5) { if (a < 0.01) discard; }\n" \
	+ "  else if (u_alpha_mode > 0.5) { if (a < u_cutoff) discard; a = 1.0; }\n" \
	+ "  else { a = 1.0; }\n" \
	+ "  // 法线贴图（MToon _BumpMap）：GLTFDocument 给蒙皮网格生成了 TANGENT/BINORMAL，\n" \
	+ "  // 发丝/衣纹起伏要参与赛璐璐明暗边界，否则色阶永远贴在平滑的插值法线上。\n" \
	+ "  vec3 N = NORMAL;\n" \
	+ "  if (u_has_normal > 0.5) {\n" \
	+ "    vec3 nm = texture(u_normal_tex, UV).xyz * 2.0 - 1.0;\n" \
	+ "    N = normalize(mat3(TANGENT, BINORMAL, NORMAL) * nm);\n" \
	+ "  }\n" \
	+ "  vec3 Nw = normalize((INV_VIEW_MATRIX * vec4(N, 0.0)).xyz);\n" \
	+ "  vec3 Vw = normalize((INV_VIEW_MATRIX * vec4(VIEW, 0.0)).xyz);\n" \
	+ "  vec3 L = normalize(u_sun);\n" \
	+ "  // MToon  shadeShift / shadeToony：半兰伯特先平移，再按 toony 收窄明暗过渡带，\n" \
	+ "  // 最后量化成三段明度；边界宽度由 1-toony 决定（toony=0.9 几乎是硬边）。\n" \
	+ "  float lam = dot(Nw, L) * 0.5 + 0.5;\n" \
	+ "  float shifted = clamp(lam * u_grade + u_shift + 0.5, 0.0, 1.0);\n" \
	+ "  float s = clamp((shifted - 0.5) / max(0.06, 1.0 - u_toony) + 0.5, 0.0, 1.0);\n" \
	+ "  float q = clamp(floor(s * u_bands + 0.15) / max(1.0, u_bands - 1.0), 0.0, 1.0);\n" \
	+ "  if (u_eye > 0.5) q = max(q, 0.62);\n" \
	+ "  vec3 shadel = mix(vec3(1.0), u_shade, 0.72);\n" \
	+ "  vec3 col = mix(base.rgb * shadel, base.rgb, q);\n" \
	+ "  col += base.rgb * (0.08 + u_indirect * 0.8);\n" \
	+ "  col *= 1.18;\n" \
	+ "  // 定向边缘光：太阳落在角色左右哪一侧决定暖/冷，逆光越正越亮，\n" \
	+ "  // 而不是一盏全角度均匀的 fresnel 白边。\n" \
	+ "  vec3 fwd = normalize(vec3(u_char_fwd.x, 0.0, u_char_fwd.z) + vec3(0.0001));\n" \
	+ "  vec3 right = normalize(cross(vec3(0.0, 1.0, 0.0), fwd));\n" \
	+ "  vec3 Lp = normalize(vec3(L.x, 0.0, L.z) + vec3(0.0001));\n" \
	+ "  float sun_side = dot(right, Lp) >= 0.0 ? 1.0 : -1.0;\n" \
	+ "  float warm = clamp(0.5 + 0.5 * dot(Nw, right) * sun_side, 0.0, 1.0);\n" \
	+ "  vec3 dir_rim = mix(u_rim_cool, u_rim_warm, warm);\n" \
	+ "  float back = clamp(dot(fwd, -Lp) * 0.5 + 0.5, 0.0, 1.0);\n" \
	+ "  float nv = clamp(dot(Nw, Vw), 0.0, 1.0);\n" \
	+ "  float fres = pow(1.0 - nv, u_rim_pow);\n" \
	+ "  float rim_f = clamp(fres + u_rim_lift * pow(1.0 - nv, 2.0), 0.0, 1.0);\n" \
	+ "  vec2 mcuv = vec2(N.x, N.y) * 0.495 + 0.5;\n" \
	+ "  vec3 rim = dir_rim * (0.35 + 0.65 * back) * rim_f\n" \
	+ "           + u_rim_color * rim_f * 0.35\n" \
	+ "           + texture(u_matcap, mcuv).rgb * fres * u_has_matcap;\n" \
	+ "  col += rim * u_rim_gain;\n" \
	+ "  vec3 H = normalize(L + Vw);\n" \
	+ "  float ndh = max(dot(Nw, H), 0.0);\n" \
	+ "  if (u_hair > 0.5) {\n" \
	+ "    // 头发高光走 _spe 发丝遮罩，是二游的「天使环」而不是普通 Blinn-Phong。\n" \
	+ "    float sp = pow(ndh, 42.0);\n" \
	+ "    col += vec3(1.0, 0.93, 0.84) * sp * texture(u_spe, UV).r * u_spec_gain * u_has_spe;\n" \
	+ "  }\n" \
	+ "  if (u_metal > 0.5) {\n" \
	+ "    // 拉链/扣件/发夹等硬质件用窄而硬的赛璐璐高光带，跟软布料拉开材质层次。\n" \
	+ "    float sp = pow(ndh, 96.0);\n" \
	+ "    col += vec3(1.0, 0.96, 0.88) * step(0.30, sp) * sp * u_spec_gain * 0.9;\n" \
	+ "  }\n" \
	+ "  ALBEDO = col;\n" \
	+ "  ALPHA = a;\n" \
	+ "}\n"
# 描边不是纯黑：MToon 的 _OutlineColor 本身就是发色/肤色系的深色，
# 再按底色染、按太阳方向做冷暖偏移，并用 _OutlineWidthTexture 逐 UV 控制粗细
# （脸部 256² 宽度图让眼线/睫毛只在需要的地方留线）。
const MTOON_OUTLINE_GLSL := "shader_type spatial;\n" \
	+ "render_mode unshaded, cull_front;\n" \
	+ "uniform sampler2D u_owt : filter_linear, repeat_disable;\n" \
	+ "uniform sampler2D u_base : source_color, filter_linear, repeat_disable;\n" \
	+ "uniform float u_width;\n" \
	+ "uniform float u_has_owt;\n" \
	+ "uniform float u_has_base;\n" \
	+ "uniform vec3 u_color : source_color;\n" \
	+ "uniform vec3 u_sun;\n" \
	+ "uniform vec3 u_rim_warm : source_color;\n" \
	+ "void vertex() {\n" \
	+ "  float w = u_width;\n" \
	+ "  if (u_has_owt > 0.5) w *= clamp(texture(u_owt, UV).r, 0.0, 1.0);\n" \
	+ "  VERTEX += NORMAL * w;\n" \
	+ "}\n" \
	+ "void fragment() {\n" \
	+ "  vec3 Nw = normalize((INV_VIEW_MATRIX * vec4(NORMAL, 0.0)).xyz);\n" \
	+ "  float lit = clamp(dot(Nw, normalize(u_sun)) * 0.5 + 0.5, 0.0, 1.0);\n" \
	+ "  vec3 ink = u_color * 0.62;\n" \
	+ "  if (u_has_base > 0.5) ink = mix(ink, texture(u_base, UV).rgb * 0.42, 0.35);\n" \
	+ "  ink *= mix(vec3(0.74, 0.84, 1.0), vec3(1.06, 0.95, 0.88), lit);\n" \
	+ "  ink += u_rim_warm * pow(lit, 3.0) * 0.10;\n" \
	+ "  ALBEDO = ink;\n" \
	+ "}\n"
const TOON_BANDS := 3.0           # 三段赛璐璐明度
const TOON_RIM_WARM := Vector3(1.00, 0.72, 0.54)   # 太阳侧轮廓：暖橙
const TOON_RIM_COOL := Vector3(0.42, 0.62, 1.00)   # 背光侧轮廓：冷蓝（呼应云海）
const OUTLINE_GAIN := 0.16        # MToon _OutlineWidth → 世界单位，随跟距保持像素宽度
var mtoon_shaders: Dictionary = {}
var mtoon_outline_mats: Array = []   # [{mat, ow}]，每帧按跟距刷新描边宽度
var mtoon_surf_mats: Array = []      # 每帧刷新人物朝向，供定向边缘光用
var mtoon_stats := {"surfaces": 0, "outlines": 0, "params": 0, "skinned": 0,
	"normals": 0, "owt": 0, "metals": 0}

func _flat_tex(c: Color) -> ImageTexture:
	var im := Image.create(1, 1, false, Image.FORMAT_RGBA8)
	im.fill(c)
	return ImageTexture.create_from_image(im)

func _mtoon_shader(mode: int) -> Shader:
	if mtoon_shaders.has(mode):
		return mtoon_shaders[mode]
	var rm := "cull_back"
	if mode == 1: rm = "cull_disabled"
	elif mode == 2: rm = "blend_mix, depth_draw_never, cull_back"
	elif mode == 3: rm = "blend_mix, depth_draw_never, cull_disabled"
	var s := Shader.new()
	s.code = "shader_type spatial;\nrender_mode unshaded, " + rm + ";\n" + MTOON_GLSL
	mtoon_shaders[mode] = s
	return s

func _apply_mtoon(state: GLTFState, sc: Node3D) -> void:
	var j: Dictionary = state.get_json()
	var ex: Dictionary = j.get("asset", {}).get("extras", {})
	var table: Array = ex.get("wb_mtoon", [])
	var names: Array = ex.get("wb_materials", [])
	if table.is_empty() or names.is_empty():
		print("[megastructure-toon] no MToon extras, keep glTF materials")
		return
	var byname := {}
	for i in range(min(table.size(), names.size())):
		byname[names[i]] = table[i]
	var imgs: Array = state.get_images()
	var texs: Array = j.get("textures", [])
	var black := _flat_tex(Color(0, 0, 0, 1))
	var outline_sh := Shader.new()
	outline_sh.code = MTOON_OUTLINE_GLSL
	var white := _flat_tex(Color(1, 1, 1, 1))
	var count := 0
	var outlines := 0
	var normals := 0
	var widths := 0
	var metals := 0
	mtoon_surf_mats.clear()
	mtoon_outline_mats.clear()
	for mi in sc.find_children("*", "MeshInstance3D", true, false):
		var inst := mi as MeshInstance3D
		var mesh: Mesh = inst.mesh
		if mesh == null:
			continue
		var surf_p: Array = []
		var surf_base: Array = []    # 原 StandardMaterial3D 的 albedo，供彩色描边染色
		for s in range(mesh.get_surface_count()):
			var src := mesh.surface_get_material(s) as StandardMaterial3D
			if src == null: continue
			var p: Dictionary = byname.get(src.resource_name, {})
			if p.is_empty(): continue
			surf_p.append(p)
			surf_base.append(src.albedo_texture)
			var mode := 0
			if p.am == 2:
				mode = 3 if p.ds == 1 else 2
			elif p.ds == 1:
				mode = 1
			var m := ShaderMaterial.new()
			m.shader = _mtoon_shader(mode)
			m.set_shader_parameter("u_albedo", src.albedo_texture if src.albedo_texture != null else black)
			m.set_shader_parameter("u_color", src.albedo_color)
			m.set_shader_parameter("u_shade", Vector3(p.sh[0], p.sh[1], p.sh[2]))
			m.set_shader_parameter("u_sun", SUN_DIR)
			m.set_shader_parameter("u_shift", p.ss)
			m.set_shader_parameter("u_toony", p.st)
			m.set_shader_parameter("u_grade", p.sg)
			m.set_shader_parameter("u_indirect", p.ii)
			m.set_shader_parameter("u_cutoff", p.co)
			m.set_shader_parameter("u_alpha_mode", p.am)
			m.set_shader_parameter("u_bands", TOON_BANDS)
			m.set_shader_parameter("u_rim_pow", clampf(float(p.get("rp", 3.0)), 1.0, 64.0))
			m.set_shader_parameter("u_rim_lift", clampf(float(p.get("rl", 0.0)), 0.0, 1.0))
			var rc: Array = p.get("rc", [0, 0, 0])
			m.set_shader_parameter("u_rim_color", Vector3(rc[0], rc[1], rc[2]))
			m.set_shader_parameter("u_rim_gain", 0.85)
			m.set_shader_parameter("u_spec_gain", 0.65)
			m.set_shader_parameter("u_hair", p.hair)
			m.set_shader_parameter("u_eye", p.eye)
			m.set_shader_parameter("u_rim_warm", TOON_RIM_WARM)
			m.set_shader_parameter("u_rim_cool", TOON_RIM_COOL)
			m.set_shader_parameter("u_char_fwd", Vector3(sin(face_yaw), 0.0, cos(face_yaw)))
			m.set_shader_parameter("u_metal", float(p.get("mt", 0)))
			mtoon_surf_mats.append(m)
			if p.get("mt", 0) == 1: metals += 1
			# staging 把 MToon _BumpMap 写成 glTF normalTexture，GLTFDocument 会挂到
			# StandardMaterial3D.normal_texture；这里转绑到自定义 shader 的切线空间采样。
			var ntex: Texture2D = white
			if src.normal_texture != null:
				ntex = src.normal_texture
				normals += 1
			m.set_shader_parameter("u_normal_tex", ntex)
			m.set_shader_parameter("u_has_normal", 1.0 if src.normal_texture != null else 0.0)
			var rimtex: Texture2D = black
			if p.rim >= 0 and p.rim < texs.size():
				var ii: int = texs[p.rim].source
				if ii < imgs.size(): rimtex = imgs[ii]
			var spetex: Texture2D = black
			if p.spe >= 0 and p.spe < texs.size():
				var si: int = texs[p.spe].source
				if si < imgs.size(): spetex = imgs[si]
			m.set_shader_parameter("u_matcap", rimtex)
			m.set_shader_parameter("u_spe", spetex)
			m.set_shader_parameter("u_has_matcap", 1.0 if p.rim >= 0 else 0.0)
			m.set_shader_parameter("u_has_spe", 1.0 if p.spe >= 0 else 0.0)
			mesh.surface_set_material(s, m)
			count += 1
		if surf_p.is_empty():
			continue
		# 反面外扩描边：复制 MeshInstance3D 与 ArrayMesh，保留相对 skeleton 路径，
		# 逐表面用同一个 cull_front shader，宽度/颜色取该表面材质的 MToon 参数。
		var dup := inst.duplicate(0) as MeshInstance3D
		dup.name = inst.name + "_Outline"
		dup.mesh = mesh.duplicate() as Mesh
		dup.skeleton = inst.skeleton
		inst.get_parent().add_child(dup)
		for s in range(dup.mesh.get_surface_count()):
			var p2: Dictionary = surf_p[mini(s, surf_p.size() - 1)]
			var om := ShaderMaterial.new()
			om.shader = outline_sh
			om.set_shader_parameter("u_color", Vector3(p2.oc[0], p2.oc[1], p2.oc[2]))
			om.set_shader_parameter("u_width", p2.ow * OUTLINE_GAIN)
			om.set_shader_parameter("u_sun", SUN_DIR)
			om.set_shader_parameter("u_rim_warm", TOON_RIM_WARM)
			var oi: int = p2.get("owt", -1)
			var ot: Texture2D = white
			if oi >= 0 and oi < texs.size():
				var oii: int = texs[oi].source
				if oii < imgs.size(): ot = imgs[oii]
				widths += 1
			om.set_shader_parameter("u_owt", ot)
			om.set_shader_parameter("u_has_owt", 1.0 if oi >= 0 else 0.0)
			var bt: Texture2D = surf_base[mini(s, surf_base.size() - 1)]
			var has_base := bt != null
			if not has_base: bt = black
			om.set_shader_parameter("u_base", bt)
			om.set_shader_parameter("u_has_base", 1.0 if has_base else 0.0)
			dup.mesh.surface_set_material(s, om)
			mtoon_outline_mats.append({"mat": om, "ow": p2.ow})
		outlines += 1
	# 描边 pass 必须仍挂在骨架上、且 ArrayMesh 带骨骼权重，否则会退化成绑定姿态的鬼影。
	var skinned := 0
	for mi in sc.find_children("*_Outline", "MeshInstance3D", true, false):
		var o := mi as MeshInstance3D
		if o.get_node_or_null(o.skeleton) is Skeleton3D and o.mesh.get_surface_count() > 0:
			if o.mesh.surface_get_format(0) & Mesh.ARRAY_FORMAT_BONES:
				skinned += 1
	mtoon_stats = {"surfaces": count, "outlines": outlines, "params": table.size(), "skinned": skinned,
		"normals": normals, "owt": widths, "metals": metals}
	print("[megastructure-toon] surfaces=%d outlines=%d skinned=%d params=%d shaders=%d bands=%.0f normals=%d widthmaps=%d metals=%d" % [
		count, outlines, skinned, table.size(), mtoon_shaders.size(), TOON_BANDS, normals, widths, metals])

func _sync_outline_width() -> void:
	# MToon 的 _OutlineWidthMode=ScreenCoordinates：跟距变化时描边保持近似像素宽度。
	var w := OUTLINE_GAIN * (0.35 + 0.065 * dist)
	for e in mtoon_outline_mats:
		(e.mat as ShaderMaterial).set_shader_parameter("u_width", e.ow * w)
	# 定向边缘光的冷暖分界跟着人物朝向走，而不是钉死在世界坐标。
	var fwd := Vector3(sin(face_yaw), 0.0, cos(face_yaw))
	for m in mtoon_surf_mats:
		(m as ShaderMaterial).set_shader_parameter("u_char_fwd", fwd)

# 现成人物 GLB 异步加载：成功就替换程序化身体，失败/离线保留程序化人形。
func _load_character() -> void:
	var req := HTTPRequest.new()
	req.timeout = 8.0
	# 默认逐帧轮询一次只收 64KB，软件渲染/低帧率时 3MB 要几十帧；
	# 线程模式下后台一次收完再回调，手机上也能立刻出现角色。
	req.use_threads = true
	add_child(req)
	req.request_completed.connect(_on_character)
	if req.request(CHAR_URL) != OK:
		print("[megastructure-char] request failed, keep procedural figure")

func _on_character(result: int, code: int, _headers: PackedStringArray, body: PackedByteArray) -> void:
	if result != HTTPRequest.RESULT_SUCCESS or code != 200:
		print("[megastructure-char] http failed result=%d code=%d, keep procedural" % [result, code])
		return
	var doc := GLTFDocument.new()
	var state := GLTFState.new()
	if doc.append_from_buffer(body, "", state) != OK:
		print("[megastructure-char] gltf parse failed, keep procedural")
		return
	var sc: Node3D = doc.generate_scene(state)
	if sc == null or figure_root == null or not is_instance_valid(figure_root):
		return
	_apply_mtoon(state, sc)
	sc.scale = Vector3.ONE * CHAR_SCALE
	sc.rotation.y = CHAR_FACING
	figure_root.add_child(sc)
	figure_body.visible = false     # 程序化身体退位，贴地软阴影继续用
	char_ap = sc.find_child("AnimationPlayer", true, false) as AnimationPlayer
	_setup_char_anim()
	var sk := sc.find_child("Skeleton3D", true, false) as Skeleton3D
	print("[megastructure-char] loaded bytes=%d bones=%d clips=%s" % [
		body.size(), sk.get_bone_count() if sk != null else 0,
		str(char_ap.get_animation_list()) if char_ap != null else "none"])

# 三段动画不是「永远循环 walk」：建一棵 AnimationTree，状态机里 idle/walk/run 三个
# AnimationNodeAnimation 状态双向 xfade，外层 AnimationNodeTimeScale 用实测速度调步频。
# AnimationNodeStateMachinePlayback.travel() 走图上的过渡，所以切换有交叉淡入；
# AnimationTree 对未覆盖的轨自动回落到绑定姿态，切 idle 不会把腿卡在走路最后一帧。
func _setup_char_anim() -> void:
	if char_ap == null:
		return
	for an in char_ap.get_animation_list():
		char_ap.get_animation(an).loop_mode = Animation.LOOP_LINEAR
	var bt := AnimationNodeBlendTree.new()
	var ts := AnimationNodeTimeScale.new()
	var sm := AnimationNodeStateMachine.new()
	bt.add_node("scale", ts)
	bt.add_node("sm", sm)
	for st in ANIM_STATES:
		var an := AnimationNodeAnimation.new()
		an.animation = StringName(st)
		sm.add_node(StringName(st), an)
	for from_st in ANIM_STATES:
		for to_st in ANIM_STATES:
			if from_st == to_st:
				continue
			var tr := AnimationNodeStateMachineTransition.new()
			tr.xfade_time = ANIM_BLEND
			tr.advance_mode = AnimationNodeStateMachineTransition.ADVANCE_MODE_AUTO
			sm.add_transition(StringName(from_st), StringName(to_st), tr)
	bt.connect_node("scale", 0, "sm")
	bt.connect_node("output", 0, "scale")
	char_tree = AnimationTree.new()
	char_tree.tree_root = bt
	figure_root.add_child(char_tree)
	char_tree.anim_player = char_tree.get_path_to(char_ap)
	char_tree.active = true
	print("[megastructure-anim] tree ready states=%s xfade=%.2f" % [str(ANIM_STATES), ANIM_BLEND])

# 状态转移只看实测速度：暂停/撞墙顶住 → idle；慢走/自动漫游 → walk；推满摇杆 → run。
# 步频 = 实测速度 / 片段名义速度，脚掌推进与人物位移同步；暂停时 TimeScale 归零冻结姿态。
func _sync_char_anim() -> void:
	if char_tree == null:
		return
	if char_playback == null:
		char_playback = char_tree.get("parameters/sm/playback") as AnimationNodeStateMachinePlayback
		if char_playback == null:
			return
		char_playback.start("idle")
	var want := "idle"
	if walking:
		if move_speed >= RUN_SPEED:
			want = "run"
		elif move_speed >= IDLE_SPEED:
			want = "walk"
	if want != char_state:
		char_playback.travel(want)
		print("[megastructure-anim] %s -> %s speed=%.2f" % [char_state, want, move_speed])
		char_state = want
	var scale := 1.0
	if not walking:
		scale = 0.0
	elif want == "walk":
		scale = clampf(move_speed / WALK_NOMINAL, 0.55, 1.5)
	elif want == "run":
		scale = clampf(move_speed / RUN_NOMINAL, 0.7, 1.4)
	char_tree.set("parameters/scale/scale", scale)

# 第三人称下这个 1.8m 的小人既是玩家也是尺度标尺：根部绕 Y 转到 face_yaw（移动方向），
# GLB 到位时由骨骼动画走，程序化身体的髋/膝/肩/肘步态只作为离线回落（此时才可见）。
func _pose_figure() -> void:
	if figure_root == null:
		return
	figure_root.position = figure_pos
	figure_root.rotation.y = face_yaw
	# GLB 到位时由状态机接管；下面这套髋/膝/肩/肘步态只作为离线回落（此时才可见）
	_sync_char_anim()
	var step := sin(t * 2.6)
	figure_body.position.y = 0.035 * absf(step)
	figure_body.rotation.x = 0.045 - 0.02 * absf(step)
	figure_body.rotation.z = 0.025 * step
	figure_head.rotation.x = -0.03 * step
	for k in range(2):
		var s := 1.0 if k == 0 else -1.0
		var swing := 0.42 * step * s
		figure_hip[k].rotation.x = swing
		figure_knee[k].rotation.x = 0.10 + 0.62 * maxf(0.0, -swing * 2.4)
		figure_arm[k].rotation.x = -0.32 * step * s + 0.05
		figure_elbow[k].rotation.x = 0.16 + 0.14 * maxf(0.0, swing)

# 场景全是 MultiMesh 实例、没有物理碰撞体，所以按贴地实心体的 x/z 矩形做轻量阻挡。
# 只列挡人的低空部分：巨环整条挂在 170m 以上高空，不列。
func _build_blockers() -> void:
	blockers = [
		# 无限墙（2600×14，含 72 根柱列 z 再外扩 3m）
		{"x0": -1300.0, "x1": 1300.0, "z0": -80.0, "z1": -60.0},
		# 主巨构 + 裙房 + 扶壁连成一片：z −345…−106，x ±450
		{"x0": -450.0, "x1": 450.0, "z0": -345.0, "z1": -106.0},
		# 那辆 4.2m 的车
		{"x0": 31.9, "x1": 36.1, "z0": 47.05, "z1": 48.95},
	]

func _blocked(p: Vector3) -> bool:
	for b in blockers:
		if p.x > b.x0 - PLAYER_R and p.x < b.x1 + PLAYER_R \
				and p.z > b.z0 - PLAYER_R and p.z < b.z1 + PLAYER_R:
			return true
	return false

# 左摇杆接管方向：按相机 yaw 拆成 forward / right（上推前进、右推向右）。
# 不推时保持原本的极慢自动漫游，继续朝 face_yaw 走 —— 巨构的尺度标尺不能站死。
# 人物朝移动方向平滑转身，相机 yaw 独立（MMO 手感）；暂停时世界时间与移动一起停。
func _step_player(delta: float) -> void:
	if not walking:
		move_speed = 0.0
		return
	var before := figure_pos
	move_speed = 0.0
	var v := stick_l
	var dir: Vector3
	var speed: float
	var boost := 1.0
	if v.length() > STICK_DEAD:
		var fwd := Vector3(sin(yaw), 0.0, cos(yaw))
		var right := Vector3(-cos(yaw), 0.0, sin(yaw))
		dir = (fwd * (-v.y) + right * v.x).normalized()
		speed = clampf(v.length(), 0.0, 1.0)
		# 摇杆推到底加速到 run 的名义速度，状态机才会真的切到 run；自动漫游仍是 walk
		boost = 1.0 + (RUN_NOMINAL / WALK_SPEED - 1.0) * clampf((speed - 0.72) / 0.28, 0.0, 1.0)
	else:
		dir = Vector3(sin(face_yaw), 0.0, cos(face_yaw))
		speed = 1.0
	face_yaw = lerp_angle(face_yaw, atan2(dir.x, dir.z), clampf(delta * 8.0, 0.0, 1.0))
	var step := WALK_SPEED * delta * speed * boost
	var np := figure_pos + dir * step
	np.x = clampf(np.x, -2400.0, 2400.0)
	np.z = clampf(np.z, -2400.0, 2400.0)
	if _blocked(np):
		# 先试沿墙滑动（分轴），撞角也不会卡死
		var sx := figure_pos + Vector3(dir.x, 0.0, 0.0) * step
		var sz := figure_pos + Vector3(0.0, 0.0, dir.z) * step
		if absf(dir.x) > 0.01 and not _blocked(sx):
			np = sx
		elif absf(dir.z) > 0.01 and not _blocked(sz):
			np = sz
		else:
			# 正面顶住：摇杆推墙就顶着（MMO 正常行为），自动漫游则掉头沿墙走，
			# 免得尺度标尺站死、基线画面变 static
			if v.length() <= STICK_DEAD:
				face_yaw += 2.4 * delta
			return
	figure_pos = np
	# 用实际位移算速度：撞墙顶住 / 沿墙滑动时步态与状态机都跟着变，不会原地踏步
	move_speed = (figure_pos - before).length() / maxf(delta, 0.0001)
	if figure_halo != null:
		figure_halo.p = figure_pos + Vector3(0, 2.2, 0)

# ------------------------------------------------------------------ 混凝土纹理
# 建筑物原本只有顶点色纯色块。场景无外部资源、pck 只放 GDScript，所以纹理在
# _ready() 里用 FastNoiseLite 程序生成为 ImageTexture，再按**世界坐标三平面采样**：
# 纹理按米铺、跨实例连续，块与块之间不会各自拉伸出一张放大噪声。
const CONCRETE_GLSL := "shader_type spatial;\n" \
	+ "uniform sampler2D u_concrete : repeat_enable, filter_linear_mipmap;\n" \
	+ "uniform float u_tile;\n" \
	+ "uniform float u_macro;\n" \
	+ "uniform sampler2D u_lightmap : repeat_disable, filter_linear;\n" \
	+ "uniform sampler2D u_facade : repeat_disable, filter_linear;\n" \
	+ "uniform float u_bake_ext;\n" \
	+ "uniform float u_facade_h;\n" \
	+ "varying vec3 v_world;\n" \
	+ "varying vec3 v_wn;\n" \
	+ "vec3 tri(vec3 w, vec2 sc) {\n" \
	+ "  return texture(u_concrete, v_world.zy * sc).rgb * w.x\n" \
	+ "       + texture(u_concrete, v_world.xz * sc).rgb * w.y\n" \
	+ "       + texture(u_concrete, v_world.xy * sc).rgb * w.z;\n" \
	+ "}\n" \
	+ "void vertex() {\n" \
	+ "  v_world = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;\n" \
	+ "  v_wn = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);\n" \
	+ "}\n" \
	+ "void fragment() {\n" \
	+ "  vec3 w = pow(abs(v_wn), vec3(4.0));\n" \
	+ "  w /= max(w.x + w.y + w.z, 0.0001);\n" \
	+ "  float macro = tri(w, vec2(1.0) / u_macro).r;\n" \
	+ "  float fine = tri(w, vec2(1.0) / u_tile).r;\n" \
	+ "  float v = 1.0 + 1.25 * (macro - 0.82) + 0.35 * (fine - 0.82);\n" \
	+ "  float vc = w.x > w.z ? v_world.z : v_world.x;\n" \
	+ "  float vj = abs(fract(vc / 12.0) - 0.5) * 2.0;\n" \
	+ "  v -= 0.10 * smoothstep(0.96, 0.999, vj);\n" \
	+ "  vec2 luv = (v_world.xz + vec2(u_bake_ext)) / (2.0 * u_bake_ext);\n" \
	+ "  vec3 lm = texture(u_lightmap, luv).rgb;\n" \
	+ "  float ao = clamp(lm.g, 0.35, 1.0);\n" \
	+ "  float hmask = 1.0 - smoothstep(20.0, 200.0, v_world.y);\n" \
	+ "  float baked = mix(1.0, ao, hmask);\n" \
	+ "  float fsun = 1.0;\n" \
	+ "  if (w.z > 0.40) {\n" \
	+ "    vec2 fuv = vec2((v_world.x + u_bake_ext) / (2.0 * u_bake_ext), v_world.y / u_facade_h);\n" \
	+ "    fsun = texture(u_facade, fuv).r;\n" \
	+ "  }\n" \
	+ "  float shadow = mix(0.92, 1.14, fsun);\n" \
	+ "  vec3 tint = mix(vec3(0.96, 0.97, 1.0), vec3(1.03, 1.0, 0.96), macro);\n" \
	+ "  vec3 gi = mix(vec3(0.94, 0.98, 1.06), vec3(1.06, 1.01, 0.95), clamp(lm.b * baked * fsun, 0.0, 1.0));\n" \
	+ "  ALBEDO = COLOR.rgb * clamp(v, 0.42, 1.45) * tint * mix(0.78, 1.10, baked) * mix(0.90, 1.06, lm.b) * gi * shadow;\n" \
	+ "  ROUGHNESS = 0.92;\n" \
	+ "  METALLIC = 0.0;\n" \
	+ "}\n"

var concrete_mat: ShaderMaterial
var bake_tex: ImageTexture
var facade_tex: ImageTexture
var bake_boxes: Array = []

func _make_concrete() -> ImageTexture:
	const N := 256
	var img := Image.create(N, N, false, Image.FORMAT_RGBA8)
	var coarse := FastNoiseLite.new()
	coarse.seed = 9137
	coarse.frequency = 0.018
	coarse.fractal_octaves = 4
	coarse.fractal_gain = 0.55
	var fine := FastNoiseLite.new()
	fine.seed = 4421
	fine.frequency = 0.16
	for y in range(N):
		for x in range(N):
			var fx := float(x)
			var fy := float(y)
			var big := coarse.get_noise_2d(fx, fy)
			var grain := fine.get_noise_2d(fx, fy)
			# 水平模板缝：每 64px 一道暗线（宏尺度 16m、细尺度 1.5m 各读一遍）
			var m := fmod(fy, 64.0)
			var seam := 1.0 if (m < 2.4 or m > 61.6) else 0.0
			# 竖向水痕：x 方向变化快、y 方向拉长
			var drip := fine.get_noise_2d(fx * 0.35, fy * 0.04)
			var v := 0.86 + 0.14 * big + 0.06 * grain - 0.34 * seam
			v -= 0.16 * smoothstep(0.35, 0.85, drip)
			v = clampf(v, 0.38, 1.0)
			img.set_pixel(x, y, Color(v, v * 0.995, v * 0.985))
	img.generate_mipmaps()
	return ImageTexture.create_from_image(img)

func _concrete_mat() -> ShaderMaterial:
	if concrete_mat != null:
		return concrete_mat
	var tex := _make_concrete()
	var s := Shader.new()
	s.code = CONCRETE_GLSL
	var m := ShaderMaterial.new()
	m.shader = s
	m.set_shader_parameter("u_concrete", tex)
	m.set_shader_parameter("u_tile", 6.0)    # 细颗粒 / 模板缝
	m.set_shader_parameter("u_macro", 64.0)  # 大尺度风化与浇筑分层，远景读得出来
	m.set_shader_parameter("u_bake_ext", BAKE_EXT)
	m.set_shader_parameter("u_facade_h", BAKE_H)
	m.set_shader_parameter("u_lightmap", _lm_or_placeholder())
	m.set_shader_parameter("u_facade", _lm_or_placeholder())
	concrete_mat = m
	return m

# ------------------------------------------------------------------ 光照图烘焙
# 场景全是 MultiMesh 且 pck 里只有 GDScript，用不了 Godot 的 LightmapGI
# （它要 UV2 + LightmapGIData 资源文件）。改成运行时把静态体块栅格化成
# 256² 的 XZ 高度场，再一次性烘焙：R=顶面高度 / G=天空可见度(AO) /
# B=沿光方向的太阳可见度；shader 按世界坐标取样，等于一张世界空间光照图。
const GROUND_GLSL := "shader_type spatial;\n" \
	+ "uniform sampler2D u_lightmap : repeat_disable, filter_linear;\n" \
	+ "uniform float u_bake_ext;\n" \
	+ "uniform vec3 u_ground_col;\n" \
	+ "varying vec3 v_world;\n" \
	+ "void vertex() {\n" \
	+ "  v_world = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;\n" \
	+ "}\n" \
	+ "void fragment() {\n" \
	+ "  vec2 luv = (v_world.xz + vec2(u_bake_ext)) / (2.0 * u_bake_ext);\n" \
	+ "  vec3 lm = texture(u_lightmap, luv).rgb;\n" \
	+ "  float ao = clamp(lm.g, 0.35, 1.0);\n" \
	+ "  ALBEDO = u_ground_col * mix(0.45, 1.10, ao) * mix(0.88, 1.06, lm.b);\n" \
	+ "  ROUGHNESS = 0.98;\n" \
	+ "}\n"

var ground_mat: ShaderMaterial
var placeholder_lm: ImageTexture

# 几何先于烘焙完成，先给一张「全天空」的 1×1 占位图，_bake_lightmap() 再换真图。
func _lm_or_placeholder() -> ImageTexture:
	if bake_tex != null:
		return bake_tex
	if placeholder_lm == null:
		var img := Image.create(1, 1, false, Image.FORMAT_RGBA8)
		img.set_pixel(0, 0, Color(1.0, 1.0, 1.0, 1.0))
		placeholder_lm = ImageTexture.create_from_image(img)
	return placeholder_lm

func _ground_mat() -> ShaderMaterial:
	if ground_mat != null:
		return ground_mat
	var s := Shader.new()
	s.code = GROUND_GLSL
	var m := ShaderMaterial.new()
	m.shader = s
	m.set_shader_parameter("u_ground_col", Vector3(GROUND_COL.r, GROUND_COL.g, GROUND_COL.b))
	m.set_shader_parameter("u_bake_ext", BAKE_EXT)
	m.set_shader_parameter("u_lightmap", _lm_or_placeholder())
	ground_mat = m
	return m

func _apply_lightmap() -> void:
	if concrete_mat != null:
		concrete_mat.set_shader_parameter("u_lightmap", bake_tex)
		concrete_mat.set_shader_parameter("u_facade", facade_tex)
	if ground_mat != null:
		ground_mat.set_shader_parameter("u_lightmap", bake_tex)

# 立面阴影图：XZ 光照图只有「顶面高度」，表达不了垂直立面上谁被谁挡。
# 再烘一张按 (x,y) 索引的正交立面图，覆盖 x ∈ ±700m、y ∈ [0,512m]：
# R = 从该立面点沿 SUN_DIR 能否看见太阳（0.30 阴影 / 1.0 亮）。
# 逆光机位下巨构正面本来就背光，烘焙后主体稳定处于阴影、冠部与 +x 边缘见光，
# 不再靠 4-split CSM 在 900m 立面上硬算（那正是 acne / 条纹 / 接触阴影脱离的来源）。
func _bake_facade() -> void:
	var n := BAKE_N
	var step := 2.0 * BAKE_EXT / float(n)
	var dy := BAKE_H / float(n)
	var depth := PackedFloat32Array()
	depth.resize(n * n)
	for k in range(n * n):
		depth[k] = -10000.0
	# 1) 栅格化「最靠前的立面表面 z」，只收主巨构立面（排除无限墙与巨环）
	for b in bake_boxes:
		var q: Quaternion = b.q
		var sz: Vector3 = b.s
		var basis := Basis(q).scaled(sz)
		var hx := 0.5 * (absf(basis.x.x) + absf(basis.y.x) + absf(basis.z.x))
		var hy := 0.5 * (absf(basis.x.y) + absf(basis.y.y) + absf(basis.z.y))
		var hz := 0.5 * (absf(basis.x.z) + absf(basis.y.z) + absf(basis.z.z))
		var p: Vector3 = b.p
		var zf := p.z + hz
		if zf < -400.0 or zf > -100.0:
			continue
		if p.x + hx < -BAKE_EXT or p.x - hx > BAKE_EXT \
				or p.y + hy < 0.0 or p.y - hy > BAKE_H:
			continue
		var ix0 := clampi(int(floor((p.x - hx + BAKE_EXT) / step)), 0, n - 1)
		var ix1 := clampi(int(floor((p.x + hx + BAKE_EXT) / step)), 0, n - 1)
		var iy0 := clampi(int(floor((p.y - hy) / dy)), 0, n - 1)
		var iy1 := clampi(int(floor((p.y + hy) / dy)), 0, n - 1)
		for iy in range(iy0, iy1 + 1):
			var row := iy * n
			for ix in range(ix0, ix1 + 1):
				var k := row + ix
				if zf > depth[k]:
					depth[k] = zf
	# 2) 每个立面 texel 沿 SUN_DIR 步进，与深度图比较得烘焙阴影
	var img := Image.create(n, n, false, Image.FORMAT_RGBA8)
	var lit := 0
	var surf := 0
	var slit := 0
	for iy in range(n):
		var y := (float(iy) + 0.5) * dy
		for ix in range(n):
			var x := -BAKE_EXT + (float(ix) + 0.5) * step
			var z0 := depth[iy * n + ix]
			var vis := 1.0
			if z0 > -9000.0:
				for i in range(1, 13):
					var d := float(i) * 18.0
					var qx := x + SUN_DIR.x * d
					var qy := y + SUN_DIR.y * d
					var qz := z0 + 1.5 + SUN_DIR.z * d
					if qx < -BAKE_EXT or qx > BAKE_EXT or qy < 0.0 or qy > BAKE_H:
						break
					var jx := clampi(int((qx + BAKE_EXT) / step), 0, n - 1)
					var jy := clampi(int(qy / dy), 0, n - 1)
					if depth[jy * n + jx] > qz:
						vis = 0.30
						break
			if z0 > -9000.0:
				surf += 1
				if vis > 0.9:
					slit += 1
			if vis > 0.9:
				lit += 1
			img.set_pixel(ix, iy, Color(vis, vis, vis, 1.0))
	facade_tex = ImageTexture.create_from_image(img)
	print("[megastructure-facade] lightmap=%dx%d lit=%d/%d surface=%d lit_surface=%d" % [n, n, lit, n * n, surf, slit])

func _bake_lightmap() -> void:
	var n := BAKE_N
	var step := 2.0 * BAKE_EXT / float(n)
	var height := PackedFloat32Array()
	height.resize(n * n)
	# 1) 栅格化：按每个实例的旋转后 AABB 覆盖的 texel 写最大顶面高度
	for b in bake_boxes:
		var q: Quaternion = b.q
		var sz: Vector3 = b.s
		var basis := Basis(q).scaled(sz)
		var hx := 0.5 * (absf(basis.x.x) + absf(basis.y.x) + absf(basis.z.x))
		var hy := 0.5 * (absf(basis.x.y) + absf(basis.y.y) + absf(basis.z.y))
		var hz := 0.5 * (absf(basis.x.z) + absf(basis.y.z) + absf(basis.z.z))
		var p: Vector3 = b.p
		if p.x + hx < -BAKE_EXT or p.x - hx > BAKE_EXT \
				or p.z + hz < -BAKE_EXT or p.z - hz > BAKE_EXT:
			continue
		var top := p.y + hy
		var ix0 := clampi(int(floor((p.x - hx + BAKE_EXT) / step)), 0, n - 1)
		var ix1 := clampi(int(floor((p.x + hx + BAKE_EXT) / step)), 0, n - 1)
		var iz0 := clampi(int(floor((p.z - hz + BAKE_EXT) / step)), 0, n - 1)
		var iz1 := clampi(int(floor((p.z + hz + BAKE_EXT) / step)), 0, n - 1)
		for iz in range(iz0, iz1 + 1):
			var row := iz * n
			for ix in range(ix0, ix1 + 1):
				var k := row + ix
				if top > height[k]:
					height[k] = top
	# 2) 地平线遮挡：4 个方向 × 3 个半径取最大仰角正切，得天空可见度
	var sky := PackedFloat32Array()
	sky.resize(n * n)
	var dirs := [Vector2(1.0, 0.0), Vector2(-1.0, 0.0), Vector2(0.0, 1.0), Vector2(0.0, -1.0)]
	var radii := [1.0, 2.0, 4.0]
	for iz in range(n):
		for ix in range(n):
			var k := iz * n + ix
			var h0 := height[k]
			var occ := 0.0
			for d in dirs:
				var ma := 0.0
				for r in radii:
					var sx := clampi(ix + int(roundf(d.x * r)), 0, n - 1)
					var sy := clampi(iz + int(roundf(d.y * r)), 0, n - 1)
					var slope: float = maxf(0.0, height[sy * n + sx] - h0) / (r * step)
					if slope > ma:
						ma = slope
				occ += ma
			sky[k] = clampf(1.0 - 0.85 * occ / float(dirs.size()), 0.0, 1.0)
	# 3) 沿 SUN_DIR 在高度场里步进，烘焙贴地阴影 / 太阳可见度
	var sun := PackedFloat32Array()
	sun.resize(n * n)
	for iz in range(n):
		for ix in range(n):
			var x := -BAKE_EXT + (float(ix) + 0.5) * step
			var z := -BAKE_EXT + (float(iz) + 0.5) * step
			var vis := 1.0
			for i in range(1, 9):
				var d := float(i) * 20.0
				var fx := (x + SUN_DIR.x * d + BAKE_EXT) / step
				var fz := (z + SUN_DIR.z * d + BAKE_EXT) / step
				if fx < 0.0 or fx >= float(n) or fz < 0.0 or fz >= float(n):
					break
				if height[int(fz) * n + int(fx)] > SUN_DIR.y * d:
					vis = 0.30
					break
			sun[iz * n + ix] = vis
	var img := Image.create(n, n, false, Image.FORMAT_RGBA8)
	var sky_sum := 0.0
	var sun_sum := 0.0
	var occ_cells := 0
	for iz in range(n):
		for ix in range(n):
			var k := iz * n + ix
			sky_sum += sky[k]
			sun_sum += sun[k]
			if height[k] > 1.0:
				occ_cells += 1
			img.set_pixel(ix, iz, Color(clampf(height[k] / BAKE_H, 0.0, 1.0), sky[k], sun[k], 1.0))
	bake_tex = ImageTexture.create_from_image(img)
	_apply_lightmap()
	print("[megastructure-bake] boxes=%d lightmap=%dx%d texel=%.2fm sky=%.3f sun=%.3f occ=%d" % [
		bake_boxes.size(), n, n, step, sky_sum / float(n * n), sun_sum / float(n * n), occ_cells])

# ------------------------------------------------------------------ 全屏后期
const POST_GLSL := "shader_type canvas_item;\n" \
	+ "uniform sampler2D screen_tex : hint_screen_texture, repeat_disable, filter_linear;\n" \
	+ "uniform vec2 u_res;\n" \
	+ "uniform float u_frame;\n" \
	+ "uniform float u_fade;\n" \
	+ "uniform float u_letterbox;\n" \
	+ "uniform float u_vignette;\n" \
	+ "uniform float u_grain;\n" \
	+ "uniform float u_chroma;\n" \
	+ "uniform vec4 u_halo[9];\n" \
	+ "uniform vec3 u_halocol[9];\n" \
	+ "uniform int u_halon;\n" \
	+ "uniform vec2 u_sun;\n" \
	+ "uniform float u_shafts;\n" \
	+ "uniform vec3 u_shaftcol;\n" \
	+ "uniform vec3 u_shadow_tint;\n" \
	+ "uniform vec3 u_high_tint;\n" \
	+ "float h12(vec2 p){ vec3 q=fract(vec3(p.xyx)*0.1031); q+=dot(q,q.yzx+33.33); return fract((q.x+q.y)*q.z); }\n" \
	+ "void fragment(){\n" \
	+ " vec2 uv=SCREEN_UV; vec2 c=uv-0.5; float r2=dot(c,c);\n" \
	+ " vec2 off=c*r2*u_chroma*8.0; vec3 col;\n" \
	+ " col.r=texture(screen_tex,uv+off).r; col.g=texture(screen_tex,uv).g; col.b=texture(screen_tex,uv-off).b;\n" \
	+ " for(int i=0;i<9;i++){ if(i>=u_halon) break;\n" \
	+ "  vec2 d=(uv-u_halo[i].xy)*vec2(u_res.x/max(u_res.y,1.0),1.0);\n" \
	+ "  float q=dot(d,d)/max(u_halo[i].z*u_halo[i].z,0.0001);\n" \
	+ "  col+=u_halocol[i]*u_halo[i].w/(1.0+q*q); }\n" \
	+ " if(u_shafts>0.001){\n" \
	+ "  vec2 dir=(u_sun-uv)/12.0; vec2 p=uv; float acc=0.0,w=1.0,wsum=0.0;\n" \
	+ "  for(int i=0;i<12;i++){ p+=dir;\n" \
	+ "   vec3 s=texture(screen_tex,clamp(p,vec2(0.0),vec2(1.0))).rgb;\n" \
	+ "   acc+=smoothstep(0.10,0.46,dot(s,vec3(0.33)))*w; wsum+=w; w*=0.92; }\n" \
	+ "  float d=length((uv-u_sun)*vec2(u_res.x/max(u_res.y,1.0),1.0));\n" \
	+ "  float beam=acc/max(wsum,0.001)*exp(-d*1.35)*smoothstep(0.0,0.12,d);\n" \
	+ "  col+=u_shaftcol*beam*u_shafts; }\n" \
	+ " float gl=dot(col,vec3(0.2126,0.7152,0.0722));\n" \
	+ " col+=u_shadow_tint*(1.0-smoothstep(0.04,0.34,gl));\n" \
	+ " col+=u_high_tint*smoothstep(0.18,0.62,gl);\n" \
	+ " col*=1.0-u_vignette*smoothstep(0.08,0.72,r2*1.9);\n" \
	+ " vec2 gq=uv*u_res/1.8+vec2(u_frame*13.7,u_frame*7.3); vec2 gi=floor(gq),gf=fract(gq);\n" \
	+ " gf=gf*gf*(3.0-2.0*gf); float fo=u_frame*0.61;\n" \
	+ " float g2=mix(mix(h12(gi+fo),h12(gi+vec2(1,0)+fo),gf.x),mix(h12(gi+vec2(0,1)+fo),h12(gi+vec2(1,1)+fo),gf.x),gf.y)-0.5;\n" \
	+ " float g1=h12(uv*u_res+u_frame*17.13)-0.5; float lum=dot(col,vec3(0.33));\n" \
	+ " col+=(g2*1.7+g1*0.35)*u_grain*(0.55+0.9*(1.0-abs(lum*2.0-0.8)));\n" \
	+ " col*=u_fade; if(abs(c.y)>0.5-u_letterbox) col=vec3(0.0);\n" \
	+ " COLOR=vec4(col,1.0);\n" \
	+ "}\n"

func _post() -> void:
	var layer := CanvasLayer.new()
	layer.layer = -1
	add_child(layer)
	var rect := ColorRect.new()
	rect.set_anchors_preset(Control.PRESET_FULL_RECT)
	rect.mouse_filter = Control.MOUSE_FILTER_IGNORE
	var sh := Shader.new()
	sh.code = POST_GLSL
	post_mat = ShaderMaterial.new()
	post_mat.shader = sh
	rect.material = post_mat
	layer.add_child(rect)
	var vp := get_viewport().get_visible_rect().size
	post_mat.set_shader_parameter("u_res", vp)
	post_mat.set_shader_parameter("u_fade", 1.0)
	post_mat.set_shader_parameter("u_letterbox", 0.0)
	post_mat.set_shader_parameter("u_vignette", 0.34)
	post_mat.set_shader_parameter("u_grain", 0.022)
	post_mat.set_shader_parameter("u_chroma", 0.0005)
	post_mat.set_shader_parameter("u_sun", Vector2(0.5, 0.5))
	post_mat.set_shader_parameter("u_shafts", 0.0)
	post_mat.set_shader_parameter("u_shaftcol", Vector3(0.90, 0.60, 0.30))
	# 三段式色彩分级：暗部补冷青、亮部补赭金，拉开冷暖对冲但不动明度结构
	post_mat.set_shader_parameter("u_shadow_tint", Vector3(-0.006, 0.002, 0.030))
	post_mat.set_shader_parameter("u_high_tint", Vector3(0.034, 0.015, -0.006))
	post_mat.set_shader_parameter("u_halon", 0)
	var hv := PackedVector4Array(); hv.resize(9)
	var hc := PackedVector3Array(); hc.resize(9)
	post_mat.set_shader_parameter("u_halo", hv)
	post_mat.set_shader_parameter("u_halocol", hc)
	# 逆光侧的天光 + 巨构顶部冷灯 + 荒原上的一点余温
	halos.append({"p": Vector3(820, 300, -1500), "r": 260.0, "c": Color(0.95, 0.60, 0.30)})
	for k in range(-1, 2):
		halos.append({"p": Vector3(float(k) * 260.0, BODY_H + 42.0, BODY_Z),
			"r": 46.0, "c": Color(0.78, 0.82, 0.90)})
	halos.append({"p": Vector3(14, 2.2, 42), "r": 2.4, "c": Color(1.0, 0.62, 0.30)})
	figure_halo = halos[halos.size() - 1]

func _update_halos() -> void:
	if post_mat == null:
		return
	var vp := get_viewport().get_visible_rect().size
	var hv := PackedVector4Array(); hv.resize(9)
	var hc := PackedVector3Array(); hc.resize(9)
	var n := 0
	for hh in halos:
		if n >= 9:
			break
		var wp: Vector3 = hh.p
		if not cam.is_position_in_frustum(wp):
			continue
		var sp := cam.unproject_position(wp)
		var d := cam.position.distance_to(wp)
		var rad := clampf(float(hh.r) / maxf(d, 1.0)
			/ maxf(2.0 * tan(deg_to_rad(cam.fov) * 0.5), 0.01), 0.03, 0.65)
		hv[n] = Vector4(sp.x / vp.x, sp.y / vp.y, rad, 0.10 * exp(-0.0009 * d))
		var cc: Color = hh.c
		hc[n] = Vector3(cc.r, cc.g, cc.b)
		n += 1
	post_mat.set_shader_parameter("u_halon", n)
	post_mat.set_shader_parameter("u_halo", hv)
	post_mat.set_shader_parameter("u_halocol", hc)
	# 逆光光源投影到屏幕：径向遮挡采样会把巨构轮廓切成放射状体积光束
	var sun := Vector3(820, 300, -1500)
	var shafts := 0.0
	if cam.is_position_in_frustum(sun):
		var ssp := cam.unproject_position(sun)
		var suv := Vector2(ssp.x / vp.x, ssp.y / vp.y)
		post_mat.set_shader_parameter("u_sun", suv)
		shafts = clampf(1.35 - (suv - Vector2(0.5, 0.5)).length() * 1.1, 0.0, 1.35)
	else:
		post_mat.set_shader_parameter("u_sun", Vector2(0.5, 0.5))
	post_mat.set_shader_parameter("u_shafts", shafts)
	post_mat.set_shader_parameter("u_frame", float(frame))

# ------------------------------------------------------------------ 电影分镜
const TIMELINE := [
	{"n": "f_void", "s": 0.0, "e": 9.0, "p": [60, 120, 1500], "g": [0, 190, -260],
		"fov": 32.0, "push": 90.0, "lb": 0.055},
	{"n": "f_scale", "s": 9.0, "e": 18.0, "p": [40, 8, 130], "g": [14, 2.2, 42],
		"fov": 58.0, "push": 22.0, "lb": 0.0},
	{"n": "f_low", "s": 18.0, "e": 27.0, "p": [10, 1.6, 65], "g": [0, 300, -260],
		"fov": 42.0, "push": 18.0, "lb": 0.0},
	{"n": "f_edge", "s": 27.0, "e": 35.0, "p": [-25, 4, 20], "g": [60, 120, -260],
		"fov": 52.0, "push": 30.0, "lb": 0.0},
	{"n": "f_arc", "s": 35.0, "e": 43.0, "p": [120, 90, 300], "g": [220, 380, -1750],
		"fov": 44.0, "push": 60.0, "lb": 0.0},
	{"n": "f_wall", "s": 43.0, "e": 51.0, "p": [-200, 12, 100], "g": [0, 20, -70],
		"fov": 36.0, "push": 55.0, "lb": 0.0},
	{"n": "f_top", "s": 51.0, "e": 58.0, "p": [0, 520, 200], "g": [0, 180, -260],
		"fov": 50.0, "push": 70.0, "lb": 0.0},
	{"n": "f_away", "s": 58.0, "e": 64.0, "p": [200, 160, 1200], "g": [0, 160, -260],
		"fov": 30.0, "push": -140.0, "lb": 0.055},
]

func _eval_shot(ct: float) -> Dictionary:
	var seg: Dictionary = TIMELINE[TIMELINE.size() - 1]
	for g in TIMELINE:
		var gg: Dictionary = g
		if ct >= float(gg.s) and ct < float(gg.e):
			seg = gg
			break
	var tl: float = ct - float(seg.s)
	var span: float = float(seg.e) - float(seg.s)
	var k := _ease3(tl / span)
	var pa: Array = seg.p
	var ga: Array = seg.g
	var p := Vector3(float(pa[0]), float(pa[1]), float(pa[2]))
	var tg := Vector3(float(ga[0]), float(ga[1]), float(ga[2]))
	# 缓慢推进：不剪辑、不疯狂运镜，让观众有时间建立尺度
	p += (tg - p).normalized() * float(seg.push) * k
	# 只在片头淡入、片尾淡出；分镜之间不黑场，靠缓慢推进建立尺度
	var fade := 1.0
	if String(seg.n) == "f_void":
		fade = _ease3(clampf((tl - 0.2) / 1.8, 0.0, 1.0))
	elif String(seg.n) == "f_away":
		fade = 1.0 - _ease3(clampf((tl - 3.2) / 2.6, 0.0, 1.0))
	return {"name": String(seg.n), "pos": p, "tgt": tg, "fov": float(seg.fov),
		"fade": fade, "letterbox": float(seg.lb)}

# ------------------------------------------------------------------ 镜头 / HUD
func _camera_and_hud() -> void:
	cam = Camera3D.new()
	cam.fov = 44.0
	cam.far = 6500.0
	add_child(cam)
	_post()
	var layer := CanvasLayer.new()
	add_child(layer)
	hud = Label.new()
	hud.position = Vector2(18, 18)
	hud.add_theme_font_size_override("font_size", 26)
	hud.add_theme_color_override("font_color", Color(0.88, 0.92, 0.96))
	layer.add_child(hud)
	shot_btn = Button.new()
	shot_btn.add_theme_font_size_override("font_size", 22)
	var vp := get_viewport().get_visible_rect().size
	shot_btn.position = Vector2(18, vp.y - 78)
	shot_btn.size = Vector2(320, 56)
	shot_btn.pressed.connect(_toggle_film)
	layer.add_child(shot_btn)
	_sync_btn()
	sticks = JoystickLayer.new()
	sticks.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	sticks.mouse_filter = Control.MOUSE_FILTER_IGNORE
	layer.add_child(sticks)
	_restick_bases()
	_apply_camera()

func _restick_bases() -> void:
	if sticks == null:
		return
	stick_vp = get_viewport().get_visible_rect().size
	sticks.base = Vector2(STICK_R + 54.0, stick_vp.y - STICK_R - 54.0)
	sticks.queue_redraw()

# 左侧 40% 归属固定摇杆，其余全是自由转视角区（MMO 手机端惯例）
func _stick_press(id: int, p: Vector2) -> void:
	if p.x < stick_vp.x * STICK_ZONE:
		if stick_l_id != -2:
			return
		stick_l_id = id
		_apply_stick(p)
		sticks.active = true
		sticks.queue_redraw()
	elif look_id == -2:
		look_id = id
		look_last = p

# 固定基座算偏移：按下点就决定方向，不用去找浮动原点
func _apply_stick(p: Vector2) -> void:
	var v := (p - sticks.base) / STICK_R
	if v.length() > 1.0:
		v = v.normalized()
	stick_l = v if v.length() > STICK_DEAD else Vector2.ZERO
	sticks.knob = stick_l
	_to_third()
	sticks.queue_redraw()

func _stick_drag(id: int, p: Vector2) -> void:
	if id == stick_l_id:
		_apply_stick(p)
	elif id == look_id:
		var rel := p - look_last
		look_last = p
		yaw -= rel.x * LOOK_SENS
		pitch = clampf(pitch + rel.y * LOOK_PITCH, -0.05, 0.80)
		_to_third()

func _stick_release(id: int) -> void:
	if id == stick_l_id:
		stick_l_id = -2
		stick_l = Vector2.ZERO
		sticks.active = false
		sticks.knob = Vector2.ZERO
		sticks.queue_redraw()
	if id == look_id:
		look_id = -2

func _sync_btn() -> void:
	if shot_btn != null:
		shot_btn.text = "镜头：电影（点回第三人称）" if film else "镜头：第三人称（点看电影）"

func _toggle_film() -> void:
	film = not film
	_sync_btn()

# 任何视角操作都把电影分镜切回可操控的第三人称
func _to_third() -> void:
	if film:
		film = false
		_sync_btn()

func _forward() -> Vector3:
	return Vector3(sin(yaw), 0.0, cos(yaw))

func _drift(p: Vector3, tg: Vector3) -> Vector3:
	var hd := p.distance_to(tg) * 0.0016
	var hx := (sin(t * 0.41 + 1.3) + 0.5 * sin(t * 0.93 + 0.4)) * hd
	var hy := (sin(t * 0.53 + 2.9) + 0.5 * sin(t * 1.11 + 1.7)) * hd * 0.6
	return Vector3(hx, hy, hx * 0.5)

func _apply_camera() -> void:
	if film:
		var sh := _eval_shot(fmod(t, DURATION))
		shot_name = String(sh.name)
		cam.fov = float(sh.fov)
		var p: Vector3 = sh.pos
		var tg: Vector3 = sh.tgt
		cam.position = p
		cam.position.y = maxf(cam.position.y, 0.6)
		cam.look_at(tg + _drift(p, tg))
		if post_mat != null:
			post_mat.set_shader_parameter("u_fade", float(sh.fade))
			post_mat.set_shader_parameter("u_letterbox", float(sh.letterbox))
	else:
		# 第三人称：相机永远在小人身后、略高于头顶，看向小人前方一点，
		# 让 1.8m 的剪影贴着画面下缘，900m 的巨构占满背景。
		cam.fov = 58.0
		var fwd := _forward()
		var cp := figure_pos - fwd * (dist * cos(pitch))
		cp.y = figure_pos.y + 1.6 + dist * sin(pitch)
		cam.position = cp
		cam.look_at(figure_pos + Vector3(0, 1.35, 0) + fwd * 8.0)
		if post_mat != null:
			post_mat.set_shader_parameter("u_fade", 1.0)
			post_mat.set_shader_parameter("u_letterbox", 0.0)

# ------------------------------------------------------------------ 生命周期
func _ready() -> void:
	_world()
	_ground()
	_megastructure()
	_arc()
	_wall()
	_figure()
	_build_blockers()
	_bake_facade()
	_bake_lightmap()
	_camera_and_hud()
	_selfcheck_stick()
	fps_t0 = Time.get_ticks_msec()
	print("[megastructure-vulkan] ready segs=%d duration=%.0f" % [SEG, DURATION])

# Xvfb 自检没有可用的触摸注入，用 -- --wb-stick=left|look 走**完整输入链路**
# （_stick_press / _apply_stick / _stick_drag），不再直接改 stick_l 绕过输入处理。
func _selfcheck_stick() -> void:
	for a in OS.get_cmdline_user_args():
		if a == "--wb-stick=left":
			# 推侧向，好和默认自动前进区分开
			var p := sticks.base + Vector2(STICK_R, 0.0)
			_stick_press(-1, p)
			_stick_drag(-1, p)
		elif a == "--wb-stick=look":
			look_auto = 40.0
		elif a == "--wb-collide":
			_selfcheck_collide()
		elif a == "--wb-anim":
			anim_stage = 1
		elif a == "--wb-toon":
			# 渲染链自检：GLB 到位后打印实际替换的 shader 表面数/描边数，
			# 而不是只靠肉眼看画面；0 说明 MToon 表没读到或材质名没对上。
			toon_check = true

# 动画状态机自检：不直接改 char_state，而是按阶段走完整输入链路，让实测速度自己驱动
# 状态转移。预期日志依次出现 idle->walk(1.60) / walk->run(2.90) / run->idle(0.00)。
func _anim_script() -> void:
	# 按帧而不是按 t：headless / Xvfb 首帧 delta 可能差很多，帧数保证三段都跑到
	anim_frames += 1
	if anim_stage == 1 and anim_frames >= 6:
		anim_stage = 2
		var p := sticks.base + Vector2(STICK_R, 0.0)
		_stick_press(-1, p)
		_stick_drag(-1, p)
	elif anim_stage == 2 and anim_frames >= 14:
		anim_stage = 3
		_stick_release(-1)
		walking = false

# 从墙前直冲无限墙跑 300s 等效步数，断言人物从不进入任何阻挡矩形、不越过墙面
func _selfcheck_collide() -> void:
	var save := figure_pos
	var fy := face_yaw
	figure_pos = Vector3(14.0, 0.0, -30.0)
	face_yaw = PI
	var inside := 0
	var past := 0
	for i in range(1200):
		_step_player(0.25)
		if _blocked(figure_pos):
			inside += 1
		if figure_pos.z < -60.0:
			past += 1
	print("[megastructure-collide] wall final=%s inside=%d past_wall=%d" % [figure_pos, inside, past])
	# 第二轮：从墙与裙房之间的空隙直冲主巨构，确认也进不去
	figure_pos = Vector3(0.0, 0.0, -90.0)
	face_yaw = PI
	var inside2 := 0
	for i in range(1200):
		_step_player(0.25)
		if _blocked(figure_pos):
			inside2 += 1
	print("[megastructure-collide] body final=%s inside=%d" % [figure_pos, inside2])
	figure_pos = save
	face_yaw = fy

func _process(delta: float) -> void:
	if walking:
		t += delta
	if sticks != null and get_viewport().get_visible_rect().size != stick_vp:
		_restick_bases()
	if anim_stage > 0:
		_anim_script()
	if look_auto > 0.0:
		if look_id == -2:
			look_id = -1
			look_last = Vector2(stick_vp.x * 0.8, stick_vp.y * 0.5)
		# 传「新位置」进去，_stick_drag 内部才会算出非零 rel 并更新 look_last
		_stick_drag(-1, look_last + Vector2(look_auto * delta, 0.0))
	_step_player(delta)
	_apply_camera()
	_pose_figure()
	_sync_outline_width()
	_pose_clouds()
	_update_halos()
	frame += 1
	if toon_check:
		toon_frames += 1
	if toon_check and not toon_reported and toon_frames >= 12:
		toon_reported = true
		print("[megastructure-toon-check] surfaces=%d outlines=%d skinned=%d params=%d shaders=%d outline_mats=%d normals=%d widthmaps=%d metals=%d" % [
			mtoon_stats.surfaces, mtoon_stats.outlines, mtoon_stats.skinned,
			mtoon_stats.params, mtoon_shaders.size(), mtoon_outline_mats.size(),
			mtoon_stats.normals, mtoon_stats.owt, mtoon_stats.metals])
	var now := Time.get_ticks_msec()
	if now - fps_t0 >= 1000:
		fps = float(frame) * 1000.0 / float(now - fps_t0)
		frame = 0
		fps_t0 = now
	if hud != null:
		hud.text = "巨构 · 绝对尺度 · %.0f fps · %s\n左下摇杆行走 · 右侧拖动转视角 · %s · 轻点%s" % [
			fps, ("电影 " + shot_name) if film else "第三人称", char_state, "暂停" if walking else "继续"]

# 用 _input 而不是 _unhandled_input：shared/godot/web_fps_touch_base.gd 已注明，
# 带全屏 HUD/Control 的工程里触摸衍生的输入会被 Control 先消费，后者收不到。
func _input(event: InputEvent) -> void:
	if event is InputEventScreenTouch:
		var st := event as InputEventScreenTouch
		if st.pressed:
			touches[st.index] = st.position
			drag_amount = 0.0
			_stick_press(st.index, st.position)
		else:
			if touches.size() == 1 and drag_amount < 10.0:
				walking = not walking
			_stick_release(st.index)
			touches.erase(st.index)
	elif event is InputEventScreenDrag:
		var sd := event as InputEventScreenDrag
		drag_amount += sd.relative.length()
		_stick_drag(sd.index, sd.position)
	elif event is InputEventMouseMotion:
		if Input.is_mouse_button_pressed(MOUSE_BUTTON_LEFT):
			var mm := event as InputEventMouseMotion
			_stick_drag(-1, mm.position)
	elif event is InputEventMouseButton:
		var mb := event as InputEventMouseButton
		if mb.button_index == MOUSE_BUTTON_LEFT:
			if mb.pressed:
				_stick_press(-1, mb.position)
			else:
				_stick_release(-1)
		elif mb.pressed and mb.button_index == MOUSE_BUTTON_WHEEL_UP:
			_to_third()
			dist = clampf(dist - 1.5, CAM_MIN, CAM_MAX)
		elif mb.pressed and mb.button_index == MOUSE_BUTTON_WHEEL_DOWN:
			_to_third()
			dist = clampf(dist + 1.5, CAM_MIN, CAM_MAX)
	elif event is InputEventMagnifyGesture:
		var mg := event as InputEventMagnifyGesture
		_to_third()
		dist = clampf(dist / mg.factor, CAM_MIN, CAM_MAX)

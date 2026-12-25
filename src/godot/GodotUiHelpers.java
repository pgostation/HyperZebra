/**
 * The handlers of HyperZebraTalk for the nodes a game's scripts make (GODOT-NODES-SPEC-ja.md §7): a node is a value in
 * gdObjects ("@n") with its class, parent, children and properties; gdUiSync draws the changed ones as spawned shapes and
 * fields at the end of a step. Registered into {@link GodotLogicHelpers} (a stack gets only the ones its code uses).
 */
final class GodotUiHelpers {
	private GodotUiHelpers() {}

	private static void h(String text) { GodotLogicHelpers.add(text); }

	static void register() {
		// ---- making and reading nodes
		h("""
			-- A node a script makes (Label.new()): a value in gdObjects with Godot's first values; sc: the game's script on it
			function gdUiNew c, sc
			  global gdObjects, gdObjectCount, gdBodies, gdTileNodes, gdAreas, gdRigids, gdNotifiers
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into o
			  put c into gdObjects[o]["@class"]
			  put sc into gdObjects[o]["@script"]
			  put c into gdObjects[o]["name"]
			  -- (3D: GODOT-NODES-SPEC-ja.md §13)
			  if gd3Class(c) then
			    gd3Init o, c
			    return o
			  end if
			  put true into gdObjects[o]["visible"]
			  put "0,0" into gdObjects[o]["position"]
			  put "0,0" into gdObjects[o]["size"]
			  put "1,1" into gdObjects[o]["scale"]
			  put 0 into gdObjects[o]["rotation"]
			  put "1,1,1,1" into gdObjects[o]["modulate"]
			  put "1,1,1,1" into gdObjects[o]["self_modulate"]
			  put 0 into gdObjects[o]["z_index"]
			  put "0,0" into gdObjects[o]["custom_minimum_size"]
			  put "0,0" into gdObjects[o]["pivot_offset"]
			  put empty into gdObjects[o]["text"]
			  if c is "Label" or c is "RichTextLabel" then
			    put 2 into gdObjects[o]["mouse_filter"]
			    put 0 into gdObjects[o]["horizontal_alignment"]
			    put 0 into gdObjects[o]["vertical_alignment"]
			    put 0 into gdObjects[o]["autowrap_mode"]
			  else
			    put 0 into gdObjects[o]["mouse_filter"]
			  end if
			  if c is "ColorRect" then put "1,1,1,1" into gdObjects[o]["color"]
			  if c is "Sprite2D" or c is "AnimatedSprite2D" then
			    put true into gdObjects[o]["centered"]
			    put "0,0" into gdObjects[o]["offset"]
			    put false into gdObjects[o]["flip_h"]
			    put false into gdObjects[o]["flip_v"]
			    put 0 into gdObjects[o]["frame"]
			    put 1 into gdObjects[o]["hframes"]
			    put 1 into gdObjects[o]["vframes"]
			    put "default" into gdObjects[o]["animation"]
			    put 0 into gdObjects[o]["frame_progress"]
			    put 1 into gdObjects[o]["speed_scale"]
			    put 1 into gdObjects[o]["@speed"]
			  end if
			  if c is "ProgressBar" or c contains "Slider" or c is "SpinBox" then
			    put 0 into gdObjects[o]["min_value"]
			    put 100 into gdObjects[o]["max_value"]
			    put 0 into gdObjects[o]["value"]
			    put true into gdObjects[o]["show_percentage"]
			  end if
			  if c is "Line2D" then
			    put 10 into gdObjects[o]["width"]
			    put "1,1,1,1" into gdObjects[o]["default_color"]
			    put false into gdObjects[o]["closed"]
			  end if
			  if c is "Polygon2D" then
			    put "1,1,1,1" into gdObjects[o]["color"]
			    put "0,0" into gdObjects[o]["offset"]
			  end if
			  if c is "Camera2D" then
			    put true into gdObjects[o]["enabled"]
			    put "1,1" into gdObjects[o]["zoom"]
			    put "0,0" into gdObjects[o]["offset"]
			    put 1 into gdObjects[o]["anchor_mode"]
			    put -10000000 into gdObjects[o]["limit_left"]
			    put -10000000 into gdObjects[o]["limit_top"]
			    put 10000000 into gdObjects[o]["limit_right"]
			    put 10000000 into gdObjects[o]["limit_bottom"]
			    gdCamAdd o
			  end if
			  if c is "CanvasLayer" then
			    put 1 into gdObjects[o]["layer"]
			    put true into gdObjects[o]["visible"]
			  end if
			  if c is "CPUParticles2D" then
			    -- (Godot's defaults; gdPartStep follows its emission)
			    put true into gdObjects[o]["emitting"]
			    put 8 into gdObjects[o]["amount"]
			    put 1 into gdObjects[o]["lifetime"]
			    put false into gdObjects[o]["one_shot"]
			    put 0 into gdObjects[o]["explosiveness"]
			    put 0 into gdObjects[o]["lifetime_randomness"]
			    put "1,0" into gdObjects[o]["direction"]
			    put 45 into gdObjects[o]["spread"]
			    put "0,980" into gdObjects[o]["gravity"]
			    put 0 into gdObjects[o]["initial_velocity_min"]
			    put 0 into gdObjects[o]["initial_velocity_max"]
			    put 1 into gdObjects[o]["scale_amount_min"]
			    put 1 into gdObjects[o]["scale_amount_max"]
			    put 0 into gdObjects[o]["damping_min"]
			    put 0 into gdObjects[o]["damping_max"]
			    put 0 into gdObjects[o]["angular_velocity_min"]
			    put 0 into gdObjects[o]["angular_velocity_max"]
			    put "1,1,1,1" into gdObjects[o]["color"]
			    put 0 into gdObjects[o]["emission_shape"]
			    put 1 into gdObjects[o]["emission_sphere_radius"]
			    put "1,1" into gdObjects[o]["emission_rect_extents"]
			    put false into gdObjects[o]["local_coords"]
			    put 1 into gdObjects[o]["speed_scale"]
			    gdPartList o
			  end if
			  -- (on its way through the walkable shapes: PATHFINDING-2D-SPEC-ja.md §8)
			  if c is "NavigationAgent2D" then
			    put 20 into gdObjects[o]["path_desired_distance"]
			    put 10 into gdObjects[o]["target_desired_distance"]
			    put 100 into gdObjects[o]["path_max_distance"]
			    put 100 into gdObjects[o]["max_speed"]
			    put false into gdObjects[o]["avoidance_enabled"]
			  end if
			  if c is "Timer" then
			    put 1 into gdObjects[o]["wait_time"]
			    put false into gdObjects[o]["one_shot"]
			    put false into gdObjects[o]["autostart"]
			    put false into gdObjects[o]["paused"]
			    put 0 into gdObjects[o]["time_left"]
			    gdTimerList o
			    put true into gdObjects[o]["@auto"]
			  end if
			  if c is "AnimationPlayer" then
			    put 1 into gdObjects[o]["speed_scale"]
			    put ".." into gdObjects[o]["root_node"]
			    put empty into gdObjects[o]["current_animation"]
			    put empty into gdObjects[o]["assigned_animation"]
			    put 0 into gdObjects[o]["current_animation_position"]
			  end if
			  if c is "GridContainer" then put 1 into gdObjects[o]["columns"]
			  if c contains "Button" or c is "CheckBox" then
			    put false into gdObjects[o]["disabled"]
			    put false into gdObjects[o]["button_pressed"]
			    put 1 into gdObjects[o]["alignment"]
			  end if
			  if c is "TextureRect" then
			    put 0 into gdObjects[o]["stretch_mode"]
			    put 0 into gdObjects[o]["expand_mode"]
			  end if
			  -- (tiles and bodies: GODOT-NODES-SPEC-ja.md §9.5)
			  if c is "TileMapLayer" then
			    put true into gdObjects[o]["collision_enabled"]
			    put o & return after gdTileNodes
			  end if
			  if c is "TileSet" then
			    put "16,16" into gdObjects[o]["tile_size"]
			    put 1 into gdObjects[o]["@physLayer"]
			  end if
			  if c is "TileSetAtlasSource" then put "16,16" into gdObjects[o]["texture_region_size"]
			  if c is "RectangleShape2D" then put "20,20" into gdObjects[o]["size"]
			  if c is "CircleShape2D" then put 10 into gdObjects[o]["radius"]
			  if c is "CapsuleShape2D" then
			    put 10 into gdObjects[o]["radius"]
			    put 30 into gdObjects[o]["height"]
			  end if
			  if c is "CollisionShape2D" then put false into gdObjects[o]["disabled"]
			  if c is "Area2D" then
			    put 1 into gdObjects[o]["collision_layer"]
			    put 1 into gdObjects[o]["collision_mask"]
			    put true into gdObjects[o]["monitoring"]
			    put true into gdObjects[o]["monitorable"]
			    put o & return after gdAreas
			  end if
			  if c is "StaticBody2D" or c is "CharacterBody2D" or c is "AnimatableBody2D" then
			    put 1 into gdObjects[o]["collision_layer"]
			    put 1 into gdObjects[o]["collision_mask"]
			    put "0,0" into gdObjects[o]["velocity"]
			    put o & return after gdBodies
			  end if
			  -- (a rigid body moved by its velocity, a notifier of the screen, a place along a path: GODOT-INTEROP-SPEC-ja.md §9.6)
			  if c is "RigidBody2D" then
			    put 1 into gdObjects[o]["collision_layer"]
			    put 1 into gdObjects[o]["collision_mask"]
			    put "0,0" into gdObjects[o]["linear_velocity"]
			    put 0 into gdObjects[o]["angular_velocity"]
			    put 1 into gdObjects[o]["gravity_scale"]
			    put o & return after gdBodies
			    put o & return after gdRigids
			  end if
			  if c is "VisibleOnScreenNotifier2D" or c is "VisibilityNotifier2D" or c is "VisibleOnScreenEnabler2D" or c is "VisibilityEnabler2D" then
			    put "-10,-10,20,20" into gdObjects[o]["rect"]
			    put o & return after gdNotifiers
			  end if
			  if c is "PathFollow2D" then
			    put 0 into gdObjects[o]["progress"]
			    put 0 into gdObjects[o]["progress_ratio"]
			    put true into gdObjects[o]["rotates"]
			    put true into gdObjects[o]["loop"]
			    put 0 into gdObjects[o]["h_offset"]
			    put 0 into gdObjects[o]["v_offset"]
			  end if
			  return o
			end gdUiNew""");
		h("""
			-- A script's node made from its class (Effects.new()): that class's node (and the classes' it extends) from now on, their self
			function gdUiOne c, scs
			  global gdOnes
			  put gdUiNew(c, item 1 of scs) into o
			  repeat for each item sc in scs
			    put o into gdOnes[sc]
			  end repeat
			  return o
			end gdUiOne""");
		h("""
			-- A node's property: a node made here keeps them, a node of the scene is its part
			-- A node's yes/no property not set: Godot's default
			function gdNDefault v, p
			  if v is not empty then return v
			  if p is among the items of "disabled,button_pressed,toggle_mode,flat,clip_text,secret,expand_icon,show_behind_parent,top_level,clip_contents,fit_content,flip_h,flip_v" then return false
			  if p is among the items of "editable,show_percentage,draw_center,selecting_enabled" then return true
			  return v
			end gdNDefault""");
		h("""
			function gdNGet n, p
			  global gdObjects
			  if n is empty then return gdNDefault(empty, p)
			  if char 1 of n is "@" then
			    if gdObjects[n]["@3d"] is true then return gd3Get(n, p)
			    -- (a script's member on a node of a card's scene, GODOT-INTEROP-SPEC-ja.md §9.6)
			    if gdObjects[n]["@key"] is not empty then
			      if gdOneHas(gdObjects[n]["@key"], p) then return gdOneGet(gdObjects[n]["@key"], p)
			    end if
			    if p is "global_position" then return gdNGlobal(n)
			    if p is "text" and gdObjects[n]["@class"] is "LineEdit" then return gdUiEdited(n)
			    if p is "@parent" and char 1 of gdObjects[n]["@parent"] is not "@" then return gdObjects[n]["@parent"]
			    return gdNDefault(gdObjects[n][p], p)
			  end if
			  -- (an autoload's or a scene's script's member)
			  if gdOneHas(n, p) then return gdOneGet(n, p)
			  if p is "text" then return gdGetText(n)
			  if p is "visible" then return gdGetVisible(n)
			  if p is "size" then return item 3 to 4 of gdUiSceneRect(n)
			  if p is "position" or p is "global_position" then return item 1 to 2 of gdUiSceneRect(n)
			  return gdNDefault(gdObjects[n][p], p)
			end gdNGet""");
		h("""
			-- A node's property changed: drawn at the end of the step (gdUiSync)
			on gdNSet n, p, v
			  global gdObjects, gdUiRestack
			  if n is empty then exit gdNSet
			  if char 1 of n is not "@" then
			    if gdOneHas(n, p) then
			      gdOneSet n, p, v
			    else if p is "text" then
			      gdSetText n, v
			    else if p is "visible" then
			      gdSetVisible n, v
			    else
			      put v into gdObjects[n][p]
			      if p is "theme" then gdUiTouchAll
			    end if
			    exit gdNSet
			  end if
			  if gdObjects[n]["@class"] is empty then exit gdNSet
			  if gdObjects[n]["@3d"] is true then
			    gd3Set n, p, v
			    exit gdNSet
			  end if
			  -- (a script's member on a node of a card's scene; a control its anchors placed is placed by the script from now on;
			  -- a place along a path: GODOT-INTEROP-SPEC-ja.md §9.6)
			  if gdObjects[n]["@key"] is not empty then
			    if gdOneHas(gdObjects[n]["@key"], p) then
			      gdOneSet gdObjects[n]["@key"], p, v
			      exit gdNSet
			    end if
			  end if
			  if p is "position" or p is "size" or p is "global_position" then put empty into gdObjects[n]["@anchors"]
			  if gdObjects[n]["@class"] is "PathFollow2D" and p is among the items of "progress,progress_ratio,h_offset,v_offset,loop,rotates" then
			    put v into gdObjects[n][p]
			    if p is "progress_ratio" then put true into gdObjects[n]["@byRatio"]
			    else if p is "progress" then put false into gdObjects[n]["@byRatio"]
			    gdPathPlace n
			    exit gdNSet
			  end if
			  if p is "frame" or p is "animation" or p is "sprite_frames" then
			    if gdObjects[n]["@class"] is "AnimatedSprite2D" then
			      gdSprSet n, p, v
			      exit gdNSet
			    end if
			  end if
			  if p is "global_position" then
			    put gdNGlobal(gdObjects[n]["@parent"]) into g
			    put (item 1 of v - item 1 of g) & "," & (item 2 of v - item 2 of g) into v
			    put "position" into p
			  end if
			  -- (shown or hidden: what the draw signals draw under it is drawn again, or hidden)
			  if p is "visible" and gdObjects[n][p] is not v then gdRedraw
			  put v into gdObjects[n][p]
			  if p is "z_index" or p is "icon" or p is "show_percentage" or p is "texture" or p is "show_behind_parent" then put true into gdUiRestack
			  -- (a Sprite2D drawn as a part or a sprite by these)
			  if gdObjects[n]["@class"] is "Sprite2D" then
			    if p is among the items of "rotation,region_enabled,hframes,vframes,modulate,self_modulate,flip_h,flip_v,material" then put true into gdUiRestack
			  end if
			  if p is "theme" then gdUiTouchAll
			  else gdNTouch n
			end gdNSet""");
		h("""
			-- A node changed: it and its descendants are placed and drawn again (in a container: the container)
			on gdNTouch n
			  global gdObjects, gdUiDirty
			  if gdObjects[n]["@3d"] is true then
			    gd3Touch n
			    exit gdNTouch
			  end if
			  repeat 32 times
			    put gdObjects[n]["@parent"] into p
			    if p is empty or char 1 of p is not "@" then exit repeat
			    if not (gdObjects[p]["@class"] contains "Container") then exit repeat
			    put p into n
			  end repeat
			  put n & return after gdUiDirty
			end gdNTouch""");
		h("""
			on gdUiTouchAll
			  global gdObjects, gdUiRoots, gdUiDirty
			  repeat for each line r in gdUiRoots
			    put gdObjects[r]["@kids"] after gdUiDirty
			  end repeat
			end gdUiTouchAll""");
		h("""
			-- Where a node is on the card (its parents' places added)
			function gdNGlobal n
			  global gdObjects
			  put 0 into x
			  put 0 into y
			  repeat 64 times
			    if n is empty or char 1 of n is not "@" then exit repeat
			    put gdObjects[n]["position"] into p
			    add item 1 of p to x
			    add item 2 of p to y
			    put gdObjects[n]["@parent"] into n
			  end repeat
			  if n is not empty then
			    put gdUiSceneRect(n) into p
			    add item 1 of p to x
			    add item 2 of p to y
			  end if
			  return x & "," & y
			end gdNGlobal""");
		h("""
			-- A node of the scene: its part's rectangle as x,y,width,height (the scene's root: the card)
			function gdUiSceneRect k
			  global gdParts
			  put empty into p
			  if gdParts is an array then put gdParts[k] into p
			  if p is not empty then
			    if word 1 of p is "field" then put the rect of card field id (word 2 of p) into r
			    else if word 1 of p is "button" then put the rect of card button id (word 2 of p) into r
			    else put the rect of card shape id (word 2 of p) into r
			    return item 1 of r & "," & item 2 of r & "," & (item 3 of r - item 1 of r) & "," & (item 4 of r - item 2 of r)
			  end if
			  return "0,0," & the width of this card & "," & the height of this card
			end gdUiSceneRect""");
		h("""
			function gdUiWithout lst, x
			  put empty into r
			  repeat for each line k in lst
			    if k is not x then put k & return after r
			  end repeat
			  return r
			end gdUiWithout""");
		// ---- the tree
		h("""
			on gdNAddChild p, c
			  global gdObjects, gdUiRoots, gdUiRestack
			  if p is empty or c is empty then exit gdNAddChild
			  if gdObjects[c]["@class"] is empty then exit gdNAddChild
			  put gdObjects[c]["@parent"] into was
			  if was is not empty then gdNRemoveChild was, c
			  put p into gdObjects[c]["@parent"]
			  put gdObjects[p]["@kids"] & c & return into gdObjects[p]["@kids"]
			  if char 1 of p is not "@" and not ((return & gdUiRoots) contains (return & p & return)) then put p & return after gdUiRoots
			  put true into gdUiRestack
			  gdNTouch c
			  gdNReady c
			end gdNAddChild""");
		h("""
			-- A node made here entered the tree: _enter_tree and _ready of the scripts on it and its children (children first)
			on gdNReady n
			  global gdObjects
			  if gdObjects[n]["@class"] is empty then exit gdNReady
			  if not gdNInTree(n) then exit gdNReady
			  gdNReadyTree n
			end gdNReady""");
		h("""
			on gdNReadyTree n
			  global gdObjects
			  repeat for each line k in gdObjects[n]["@kids"]
			    gdNReadyTree k
			  end repeat
			  if gdObjects[n]["@ready"] is not true and gdObjects[n]["@script"] is not empty then
			    put true into gdObjects[n]["@ready"]
			    gdReadyOf n
			  end if
			end gdNReadyTree""");
		h("""
			-- Where node n draws: its place, scale and turn and its parents' as a,b,c,d,x,y (x' = a·x + c·y + x, y' = b·x + d·y + y)
			function gdNXf n
			  global gdObjects
			  put empty into chain
			  put empty into base
			  repeat 64 times
			    if n is empty or char 1 of n is not "@" or gdObjects[n]["@class"] is empty then exit repeat
			    put gdObjects[n]["@parent"] into p
			    -- (a node a container places: from the place the container gave it)
			    if char 1 of p is "@" and gdObjects[p]["@class"] contains "Container" and gdObjects[n]["@g"] is not empty then
			      put gdObjects[n]["@g"] into g
			      put gdObjects[n]["@gs"] into s
			      if s is empty then put 1 into s
			      put s & ",0,0," & s & "," & item 1 of g & "," & item 2 of g into base
			      put empty into n
			      exit repeat
			    end if
			    put n & return before chain
			    put p into n
			  end repeat
			  if base is empty then
			    if n is not empty then
			      put gdUiSceneRect(n) into r
			      put "1,0,0,1," & item 1 of r & "," & item 2 of r into base
			    else put "1,0,0,1,0,0" into base
			  end if
			  put base into m
			  repeat for each line k in chain
			    put gdNLocalXf(k) into q
			    put gdXfMul(m, q) into m
			  end repeat
			  return m
			end gdNXf""");
		h("""
			-- A node's transform on the card: gdNXf, and the camera's view for the nodes of its layer (the sprites have the
			-- camera as the card's spriteScroll instead)
			function gdNXfV n
			  global gdObjects, gdCamOn, gdCamL, gdCamT, gdCamZ
			  put gdNXf(n) into m
			  if gdCamOn is not true or gdObjects[n]["@layer"] + 0 is not 0 then return m
			  return gdXfMul(gdCamXf(n), m)
			end gdNXfV""");
		h("""
			-- The camera's view as a transform, for a node of its layer (else empty)
			function gdCamXf n
			  global gdObjects, gdCamOn, gdCamL, gdCamT, gdCamZ
			  if gdCamOn is not true or n is "-" or gdObjects[n]["@layer"] + 0 is not 0 then return empty
			  return gdCamZ & ",0,0," & gdCamZ & "," & (-gdCamL * gdCamZ) & "," & (-gdCamT * gdCamZ)
			end gdCamXf""");
		h("""
			on gdCamAdd o
			  global gdCameras, gdUiRestack
			  put o & return after gdCameras
			  put true into gdUiRestack
			end gdCamAdd""");
		h("""
			-- The Camera2D that shows the canvas: one made current, else the first enabled one in the tree
			function gdCamCurrent
			  global gdCameras, gdObjects
			  put empty into first
			  put empty into keep
			  repeat for each line c in gdCameras
			    if gdObjects[c]["@class"] is empty then next repeat
			    put c & return after keep
			    if first is not empty then next repeat
			    if gdObjects[c]["enabled"] is false or not gdNInTree(c) then next repeat
			    if gdObjects[c]["@current"] is true then return c
			    put c into first
			  end repeat
			  put keep into gdCameras
			  return first
			end gdCamCurrent""");
		h("""
			-- The camera's view: the top left of the card in the canvas (Godot's: the camera's place, the middle with
			-- anchor_mode 1, kept in its limits, then its offset) and its zoom; empty when no camera shows the canvas
			function gdCamView
			  global gdObjects
			  put gdCamCurrent() into c
			  if c is empty then return empty
			  put gdNXf(c) into m
			  put item 1 of gdObjects[c]["zoom"] into z
			  if z is empty or z <= 0 then put 1 into z
			  put the width of this card / z into vw
			  put the height of this card / z into vh
			  put item 5 of m into l
			  put item 6 of m into t
			  if gdObjects[c]["anchor_mode"] is not 0 then
			    subtract vw / 2 from l
			    subtract vh / 2 from t
			  end if
			  if l < gdObjects[c]["limit_left"] then put gdObjects[c]["limit_left"] into l
			  if l + vw > gdObjects[c]["limit_right"] then put gdObjects[c]["limit_right"] - vw into l
			  if t + vh > gdObjects[c]["limit_bottom"] then put gdObjects[c]["limit_bottom"] - vh into t
			  if t < gdObjects[c]["limit_top"] then put gdObjects[c]["limit_top"] into t
			  add item 1 of gdObjects[c]["offset"] to l
			  add item 2 of gdObjects[c]["offset"] to t
			  return l & "," & t & "," & z
			end gdCamView""");
		h("""
			-- Each frame: when the camera's view changed, the sprite layer scrolled (and zoomed) and the parts of its layer put again
			on gdCamStep
			  global gdCameras, gdCamOn, gdCamL, gdCamT, gdCamZ, gdCamWas, gdUiOrder, gdObjects, gdDrawOf, gdDrawWanted
			  if gdCameras is empty and gdCamOn is not true then exit gdCamStep
			  put gdCamView() into v
			  if v is gdCamWas then exit gdCamStep
			  put v into gdCamWas
			  if v is empty then
			    put false into gdCamOn
			    put 0 into gdCamL
			    put 0 into gdCamT
			    put 1 into gdCamZ
			  else
			    put true into gdCamOn
			    put item 1 of v into gdCamL
			    put item 2 of v into gdCamT
			    put item 3 of v into gdCamZ
			  end if
			  set the spriteScroll of this card to gdCamL & "," & gdCamT
			  if gdCamZ >= 0.1 and gdCamZ <= 10 and the spriteZoom of this card is not gdCamZ then set the spriteZoom of this card to gdCamZ
			  -- (what the nodes draw: drawn again, all, in this frame)
			  put true into gdDrawWanted
			  repeat for each line k in gdUiOrder
			    if gdObjects[k]["@layer"] + 0 is not 0 then next repeat
			    if char 1 of k is not "@" then next repeat
			    put gdObjects[k]["@made"] into md
			    if md is empty or md is "sprite" then next repeat
			    gdUiParts k
			  end repeat
			end gdCamStep""");
		h("""
			-- A node's own transform: place, then turn and scale about its pivot
			function gdNLocalXf k
			  global gdObjects
			  put gdObjects[k]["position"] into pos
			  put gdObjects[k]["rotation"] into r
			  if r is empty then put 0 into r
			  put gdObjects[k]["scale"] into sc
			  if sc is empty then put "1,1" into sc
			  put gdObjects[k]["pivot_offset"] into pv
			  if pv is empty then put "0,0" into pv
			  put cos(r) into cr
			  put sin(r) into sr
			  put cr * item 1 of sc into a
			  put sr * item 1 of sc into b
			  put -sr * item 2 of sc into c
			  put cr * item 2 of sc into d
			  put item 1 of pos + item 1 of pv - (a * item 1 of pv + c * item 2 of pv) into x
			  put item 2 of pos + item 2 of pv - (b * item 1 of pv + d * item 2 of pv) into y
			  return a & "," & b & "," & c & "," & d & "," & x & "," & y
			end gdNLocalXf""");
		h("""
			-- Transform2D(rotation, origin)
			function gdXfRot r, o
			  return cos(r) & "," & sin(r) & "," & (-sin(r)) & "," & cos(r) & "," & item 1 of o & "," & item 2 of o
			end gdXfRot""");
		h("""
			function gdXfScale v
			  return item 1 of v & ",0,0," & item 2 of v & ",0,0"
			end gdXfScale""");
		h("""
			function gdXfBasis m
			  return item 1 to 4 of m & ",0,0"
			end gdXfBasis""");
		h("""
			-- A transform's point (Transform2D * Vector2)
			function gdXfPoint m, p
			  return (item 1 of m * item 1 of p + item 3 of m * item 2 of p + item 5 of m) & "," & (item 2 of m * item 1 of p + item 4 of m * item 2 of p + item 6 of m)
			end gdXfPoint""");
		h("""
			function gdXfPoints m, ps
			  put empty into r
			  repeat with i = 0 to gdLen(ps) - 1
			    put gdXfPoint(m, ps[i]) into r[i]
			  end repeat
			  return r
			end gdXfPoints""");
		h("""
			function gdXfInvert m
			  put item 1 of m * item 4 of m - item 3 of m * item 2 of m into dt
			  if dt = 0 then return "1,0,0,1,0,0"
			  put item 4 of m / dt into a
			  put -item 2 of m / dt into b
			  put -item 3 of m / dt into c
			  put item 1 of m / dt into d
			  return a & "," & b & "," & c & "," & d & "," & (-(a * item 5 of m + c * item 6 of m)) & "," & (-(b * item 5 of m + d * item 6 of m))
			end gdXfInvert""");
		h("""
			function gdXfScaleOf m
			  put sqrt(item 1 of m ^ 2 + item 2 of m ^ 2) into sx
			  put sqrt(item 3 of m ^ 2 + item 4 of m ^ 2) into sy
			  if item 1 of m * item 4 of m - item 3 of m * item 2 of m < 0 then put -sy into sy
			  return sx & "," & sy
			end gdXfScaleOf""");
		h("""
			function gdXfLerp m, q, w
			  put empty into r
			  repeat with i = 1 to 6
			    put (item i of m + (item i of q - item i of m) * w) & "," after r
			  end repeat
			  delete last char of r
			  return r
			end gdXfLerp""");
		h("""
			function gdXfMul m, q
			  put item 1 of m into a1
			  put item 2 of m into b1
			  put item 3 of m into c1
			  put item 4 of m into d1
			  put item 1 of q into a2
			  put item 2 of q into b2
			  put item 3 of q into c2
			  put item 4 of q into d2
			  return (a1 * a2 + c1 * b2) & "," & (b1 * a2 + d1 * b2) & "," & (a1 * c2 + c1 * d2) & "," & (b1 * c2 + d1 * d2) & "," & (a1 * item 5 of q + c1 * item 6 of q + item 5 of m) & "," & (b1 * item 5 of q + d1 * item 6 of q + item 6 of m)
			end gdXfMul""");
		h("""
			-- Whether a node made here is in the tree (its parents go up to a node of the scene)
			function gdNInTree n
			  global gdObjects
			  repeat 64 times
			    if n is empty then return false
			    if char 1 of n is not "@" then return true
			    if gdObjects[n]["@class"] is empty then return false
			    put gdObjects[n]["@parent"] into n
			  end repeat
			  return false
			end gdNInTree""");
		h("""
			-- A node made from a class made with new() that steps or draws: gdLiveStep and gdLiveDraw go through them
			on gdLiveAdd o
			  global gdLiveNew
			  put o & return after gdLiveNew
			end gdLiveAdd""");
		h("""
			-- Node.reparent(p, keep): taken from its parent and added to p; its place on the screen kept (keep_global_transform)
			on gdNReparent n, p, keep
			  global gdObjects
			  if n is empty or char 1 of n is not "@" or gdObjects[n]["@class"] is empty then exit gdNReparent
			  if gdObjects[n]["@3d"] is true then
			    gd3Reparent n, p, keep
			    exit gdNReparent
			  end if
			  if keep is not false then put gdNXf(n) into g
			  put gdObjects[n]["@parent"] into was
			  if was is not empty then gdNRemoveChild was, n
			  gdNAddChild p, n
			  if keep is false or gdObjects[n]["position"] is empty then exit gdNReparent
			  put gdNXf(p) into m
			  put item 1 of m * item 4 of m - item 2 of m * item 3 of m into det
			  if det = 0 then exit gdNReparent
			  put item 5 of g - item 5 of m into dx
			  put item 6 of g - item 6 of m into dy
			  gdNSet n, "position", ((item 4 of m * dx - item 3 of m * dy) / det) & "," & ((item 1 of m * dy - item 2 of m * dx) / det)
			end gdNReparent""");
		h("""
			on gdNRemoveChild p, c
			  global gdObjects
			  if p is empty or c is empty then exit gdNRemoveChild
			  if gdObjects[c]["@parent"] is not p then exit gdNRemoveChild
			  put gdUiWithout(gdObjects[p]["@kids"], c) into gdObjects[p]["@kids"]
			  put empty into gdObjects[c]["@parent"]
			  gdUiDropParts c
			  if char 1 of p is "@" and gdObjects[p]["@class"] contains "Container" then gdNTouch p
			end gdNRemoveChild""");
		h("""
			-- queue_free, free: the node and its descendants go (their parts too)
			on gdNFree n
			  global gdObjects
			  if n is empty or char 1 of n is not "@" then exit gdNFree
			  if gdObjects[n]["@class"] is empty then exit gdNFree
			  put gdObjects[n]["@parent"] into p
			  if p is not empty then gdNRemoveChild p, n
			  gdUiForget n
			end gdNFree""");
		h("""
			-- A card's scene opened again (GODOT-INTEROP-SPEC-ja.md §9.6): the nodes made under its root the last time freed
			on gdCardClear r
			  global gdObjects
			  -- (their parts went with the card when it was left: not deleted again)
			  gdUiForgetParts
			  put gdObjects[r]["@kids"] into ks
			  repeat for each line k in ks
			    if char 1 of k is "@" then gdNFree k
			  end repeat
			  put empty into gdObjects[r]["@kids"]
			end gdCardClear""");
		h("""
			-- A PathFollow2D's place on its Path2D's curve: progress along it (or progress_ratio of its length), turned along it
			on gdPathPlace n
			  global gdObjects
			  put gdObjects[n]["@parent"] into p
			  if char 1 of p is not "@" or gdObjects[p]["@class"] is not "Path2D" then exit gdPathPlace
			  put gdObjects[p]["curve"] into cv
			  if cv is empty then exit gdPathPlace
			  put gdObjects[cv]["@pts"] into pts
			  replace "|" with return in pts
			  if pts is empty then exit gdPathPlace
			  put 0 into total
			  put empty into prev
			  repeat for each line q in pts
			    if prev is not empty then add sqrt((item 1 of q - item 1 of prev) ^ 2 + (item 2 of q - item 2 of prev) ^ 2) to total
			    put q into prev
			  end repeat
			  if gdObjects[n]["@byRatio"] is true then
			    put gdObjects[n]["progress_ratio"] * total into d
			  else
			    put gdObjects[n]["progress"] into d
			  end if
			  if d is not a number then put 0 into d
			  if gdObjects[n]["loop"] is not false and total > 0 then
			    put d mod total into d
			    if d < 0 then
			      add total to d
			    end if
			  else
			    put max(0, min(total, d)) into d
			  end if
			  put d into gdObjects[n]["progress"]
			  if total > 0 then put d / total into gdObjects[n]["progress_ratio"]
			  put line 1 of pts into pt
			  put 0 into ang
			  put empty into prev
			  put 0 into acc
			  repeat for each line q in pts
			    if prev is not empty then
			      put sqrt((item 1 of q - item 1 of prev) ^ 2 + (item 2 of q - item 2 of prev) ^ 2) into sl
			      if sl > 0 then
			        put gdAtan2(item 2 of q - item 2 of prev, item 1 of q - item 1 of prev) into ang
			        if acc + sl >= d then
			          put (d - acc) / sl into u
			          put (item 1 of prev + u * (item 1 of q - item 1 of prev)) & "," & (item 2 of prev + u * (item 2 of q - item 2 of prev)) into pt
			          exit repeat
			        end if
			        add sl to acc
			        put q into pt
			      end if
			    end if
			    put q into prev
			  end repeat
			  put gdObjects[n]["h_offset"] + 0 into ho
			  put gdObjects[n]["v_offset"] + 0 into vo
			  put (item 1 of pt + ho * cos(ang) - vo * sin(ang)) & "," & (item 2 of pt + ho * sin(ang) + vo * cos(ang)) into gdObjects[n]["position"]
			  if gdObjects[n]["rotates"] is not false then put ang into gdObjects[n]["rotation"]
			  gdNTouch n
			end gdPathPlace""");
		h("""
			-- Godot's physics step for 2D nodes of the game (GODOT-INTEROP-SPEC-ja.md §9.6): the rigid bodies moved by their velocities
			-- (and gravity), what entered and left the areas (their signals connected), the notifiers' screen_entered and screen_exited
			on gdPhys2DStep dt
			  global gdObjects, gdRigids, gdAreas, gdNotifiers, gdCamOn, gdCamL, gdCamT, gdCamZ
			  if gdRigids is not empty then
			    put empty into keep
			    repeat for each line b in gdRigids
			      if b is empty or gdObjects[b]["@class"] is not "RigidBody2D" then next repeat
			      put b & return after keep
			      if gdObjects[b]["freeze"] is true or gdObjects[b]["sleeping"] is true then next repeat
			      if not gdNInTree(b) then next repeat
			      put gdObjects[b]["linear_velocity"] into v
			      put gdObjects[b]["gravity_scale"] into gs
			      if gs is not a number then put 1 into gs
			      if gs is not 0 then
			        put item 1 of v & "," & (item 2 of v + 980 * gs * dt) into v
			        put v into gdObjects[b]["linear_velocity"]
			      end if
			      put gdObjects[b]["position"] into ps
			      gdNSet b, "position", (item 1 of ps + item 1 of v * dt) & "," & (item 2 of ps + item 2 of v * dt)
			      put gdObjects[b]["angular_velocity"] into av
			      if av is a number and av is not 0 and gdObjects[b]["lock_rotation"] is not true then gdNSet b, "rotation", gdObjects[b]["rotation"] + av * dt
			    end repeat
			    put keep into gdRigids
			  end if
			  put gdAreas into ars
			  repeat for each line ar in ars
			    if ar is empty or gdObjects[ar]["@class"] is not "Area2D" then next repeat
			    repeat for each item kind in "bodies,areas"
			      if kind is "bodies" then put "body" into s
			      else put "area" into s
			      if gdObjects[ar]["@sig/" & s & "_entered"] is not an array and gdObjects[ar]["@sig/" & s & "_exited"] is not an array then next repeat
			      put empty into now
			      if gdNInTree(ar) then
			        put gdAreaOverlaps(ar, kind) into ov
			        if ov is an array then
			          repeat with i = 0 to the number of elements of ov - 1
			            put ov[i] & return after now
			          end repeat
			        end if
			      end if
			      put gdObjects[ar]["@in/" & kind] into was
			      put now into gdObjects[ar]["@in/" & kind]
			      repeat for each line o in now
			        if not (o is among the lines of was) then gdNEmit ar, s & "_entered", o
			      end repeat
			      repeat for each line o in was
			        if not (o is among the lines of now) then gdNEmit ar, s & "_exited", o
			      end repeat
			    end repeat
			  end repeat
			  if gdNotifiers is not empty then
			    put empty into keep
			    put gdNotifiers into nts
			    repeat for each line nt in nts
			      if nt is empty or gdObjects[nt]["@class"] is empty then next repeat
			      put nt & return after keep
			      put false into vis
			      if gdNInTree(nt) then
			        put gdObjects[nt]["rect"] into rc
			        put gdNXf(nt) into m
			        put empty into bx
			        repeat for each item c in "0,1,2,3"
			          put item 1 of rc into x
			          put item 2 of rc into y
			          if c is 1 or c is 2 then add item 3 of rc to x
			          if c >= 2 then add item 4 of rc to y
			          put item 1 of m * x + item 3 of m * y + item 5 of m into gx
			          put item 2 of m * x + item 4 of m * y + item 6 of m into gy
			          if gdCamOn is true then
			            put (gx - gdCamL) * gdCamZ into gx
			            put (gy - gdCamT) * gdCamZ into gy
			          end if
			          if bx is empty then put gx & "," & gy & "," & gx & "," & gy into bx
			          else put min(item 1 of bx, gx) & "," & min(item 2 of bx, gy) & "," & max(item 3 of bx, gx) & "," & max(item 4 of bx, gy) into bx
			        end repeat
			        put item 1 of bx < the width of this card and item 3 of bx > 0 and item 2 of bx < the height of this card and item 4 of bx > 0 into vis
			      end if
			      if vis is not (gdObjects[nt]["@onScreen"] is true) then
			        put vis into gdObjects[nt]["@onScreen"]
			        if vis then gdNEmit nt, "screen_entered"
			        else gdNEmit nt, "screen_exited"
			      end if
			    end repeat
			    put keep into gdNotifiers
			  end if
			end gdPhys2DStep""");
		h("""
			on gdUiForget n
			  global gdObjects, gdUiHot, gdUiDown, gdUiFocus
			  repeat for each line k in gdObjects[n]["@kids"]
			    gdUiForget k
			  end repeat
			  gdUiDropOwn n
			  gdDrawDrop n
			  gdUiDropSprite n
			  put empty into gdObjects[n]
			  if gdUiHot is n then put empty into gdUiHot
			  if gdUiDown is n then put empty into gdUiDown
			  if gdUiFocus is n then put empty into gdUiFocus
			end gdUiForget""");
		h("""
			function gdNValid n
			  global gdObjects
			  if n is empty then return false
			  if char 1 of n is not "@" then return true
			  return gdObjects[n]["@class"] is not empty
			end gdNValid""");
		h("""
			-- get_children(): an array from 0
			function gdNKids n
			  global gdObjects
			  put empty into r
			  put 0 into i
			  repeat for each line k in gdObjects[n]["@kids"]
			    put k into r[i]
			    add 1 to i
			  end repeat
			  return r
			end gdNKids""");
		h("""
			function gdNKid n, i
			  global gdObjects
			  put gdObjects[n]["@kids"] into ks
			  if i < 0 then add the number of lines of ks to i
			  return line i + 1 of ks
			end gdNKid""");
		h("""
			function gdNKidCount n
			  global gdObjects
			  return the number of lines of gdObjects[n]["@kids"]
			end gdNKidCount""");
		h("""
			function gdNIndex n
			  global gdObjects
			  put 0 into i
			  repeat for each line k in gdObjects[gdObjects[n]["@parent"]]["@kids"]
			    if k is n then return i
			    add 1 to i
			  end repeat
			  return -1
			end gdNIndex""");
		h("""
			on gdNMoveChild p, c, i
			  global gdObjects, gdUiRestack
			  put gdUiWithout(gdObjects[p]["@kids"], c) into ks
			  if i < 0 then add the number of lines of ks + 1 to i
			  put empty into r
			  put 0 into j
			  repeat for each line k in ks
			    if j is i then put c & return after r
			    put k & return after r
			    add 1 to j
			  end repeat
			  if j <= i then put c & return after r
			  put r into gdObjects[p]["@kids"]
			  put true into gdUiRestack
			  gdNTouch c
			end gdNMoveChild""");
		h("""
			-- get_node(path) from a node: its children by their names ("a/b", ".." the parent)
			function gdNFind n, path
			  global gdObjects
			  if path is empty then return empty
			  repeat for each item w in replaceText(path, "/", ",")
			    if w is empty or w is "." then next repeat
			    if w is ".." then
			      put gdObjects[n]["@parent"] into n
			      next repeat
			    end if
			    put empty into f
			    repeat for each line k in gdObjects[n]["@kids"]
			      if gdObjects[k]["name"] is w then
			        put k into f
			        exit repeat
			      end if
			    end repeat
			    if f is empty then return empty
			    put f into n
			  end repeat
			  return n
			end gdNFind""");
		h("""
			function gdNAncestorOf anc, n
			  global gdObjects
			  repeat 64 times
			    put gdObjects[n]["@parent"] into n
			    if n is empty then return false
			    if n is anc then return true
			  end repeat
			  return false
			end gdNAncestorOf""");
		h("""
			function gdNVisibleInTree n
			  global gdObjects
			  repeat 64 times
			    if n is empty then return true
			    if char 1 of n is not "@" then return gdGetVisible(n)
			    if gdObjects[n]["visible"] is false then return false
			    put gdObjects[n]["@parent"] into n
			  end repeat
			  return true
			end gdNVisibleInTree""");
		h("""
			-- Whether a node is of a class (its Godot class, the classes over it, the game's script on it)
			function gdNIs x, t
			  global gdObjects
			  if x is empty or char 1 of x is not "@" then return false
			  put gdObjects[x]["@class"] into c
			  if c is empty then return false
			  if c is t or gdObjects[x]["@script"] is t then return true
			  if t is "Node" or t is "Object" then return true
			  if t is "CanvasItem" then return c is not "Timer" and c is not "AnimationPlayer"
			  if t is "Node2D" then return c contains "2D"
			  if t is "Control" then return not (c contains "2D")
			  if t is "BaseButton" then return c contains "Button" or c is "CheckBox"
			  if t is "Button" then return c is "CheckBox" or c is "CheckButton" or c is "OptionButton" or c is "MenuButton" or c is "ColorPickerButton"
			  if t is "Container" then return c contains "Container"
			  if t is "BoxContainer" then return c is "HBoxContainer" or c is "VBoxContainer"
			  if t is "Range" then return c is "ProgressBar" or c contains "Slider" or c is "SpinBox" or c is "TextureProgressBar"
			  if t is "Label" then return false
			  return false
			end gdNIs""");
		// ---- groups and find_children (GODOT-NODES-SPEC-ja.md §12)
		h("""
			-- add_to_group: the groups a node is in kept on it, the nodes of a group in gdGroups
			on gdNGroupAdd n, g
			  global gdObjects, gdGroups
			  if n is empty or gdNInGroup(n, g) then exit gdNGroupAdd
			  put g & return after gdObjects[n]["@groups"]
			  put n & return after gdGroups[g]
			end gdNGroupAdd""");
		h("""
			on gdNGroupRemove n, g
			  global gdObjects, gdGroups
			  put gdUiWithout(gdObjects[n]["@groups"], g) into gdObjects[n]["@groups"]
			  put gdUiWithout(gdGroups[g], n) into gdGroups[g]
			end gdNGroupRemove""");
		h("""
			function gdNInGroup n, g
			  global gdObjects
			  if n is empty then return false
			  return (return & gdObjects[n]["@groups"]) contains (return & g & return)
			end gdNInGroup""");
		h("""
			-- get_tree().get_nodes_in_group(g): the group's nodes in the tree, in the order they joined; the ones freed dropped
			function gdNGroup g
			  global gdObjects, gdGroups
			  put empty into r
			  put empty into keep
			  put 0 into i
			  repeat for each line n in gdGroups[g]
			    if n is empty then next repeat
			    if char 1 of n is "@" and gdObjects[n]["@class"] is empty then next repeat
			    if not gdNInGroup(n, g) then next repeat
			    put n & return after keep
			    if not gdNInTree(n) then next repeat
			    put n into r[i]
			    add 1 to i
			  end repeat
			  put keep into gdGroups[g]
			  return r
			end gdNGroup""");
		h("""
			function gdNGroupFirst g
			  put gdNGroup(g) into r
			  return r[0]
			end gdNGroupFirst""");
		h("""
			-- find_children(pattern, type, recursive): the descendants whose names match (* and ?) and that are of the class, depth first
			function gdNFindKids n, pat, t, rec
			  global gdObjects
			  put empty into r
			  put 0 into i
			  put gdObjects[n]["@kids"] into todo
			  repeat while todo is not empty
			    put line 1 of todo into k
			    delete line 1 of todo
			    if k is empty then next repeat
			    if (t is empty or gdNIs(k, t)) and gdGlob(gdObjects[k]["name"], pat) then
			      put k into r[i]
			      add 1 to i
			    end if
			    if rec is not false and gdObjects[k]["@kids"] is not empty then put gdObjects[k]["@kids"] & todo into todo
			  end repeat
			  return r
			end gdNFindKids""");
		h("""
			-- A name matched by a pattern with * (any characters) and ? (one)
			function gdGlob s, pat
			  if pat is empty or pat is "*" then return true
			  put empty into re
			  repeat for each char ch in pat
			    if ch is "*" then
			      put ".*" after re
			    else if ch is "?" then
			      put "." after re
			    else if "\\^$.|+()[]{}" contains ch then
			      put "\\" & ch after re
			    else
			      put ch after re
			    end if
			  end repeat
			  return matchText(s, "^" & re & "$")
			end gdGlob""");
		h("""
			-- move_to_front(): the last of its parent's children, drawn over the others
			on gdNToFront n
			  global gdObjects
			  put gdObjects[n]["@parent"] into p
			  if p is not empty then gdNMoveChild p, n, -1
			end gdNToFront""");
		// ---- signals of the nodes: what is connected is called (a handler's name, or one bound to values)
		h("""
			on gdNConnect n, sig, c, flags
			  global gdObjects
			  if n is empty or c is empty then exit gdNConnect
			  -- (CONNECT_ONE_SHOT: called by the next emit, then let go)
			  if flags is a number and (flags div 4) mod 2 is 1 then
			    put gdObjects[n]["@once/" & sig] into cs
			    if cs is an array then put the number of elements of cs into k else put 0 into k
			    put c into gdObjects[n]["@once/" & sig][k]
			    exit gdNConnect
			  end if
			  put gdObjects[n]["@sig/" & sig] into cs
			  if cs is an array then put the number of elements of cs into k else put 0 into k
			  put c into gdObjects[n]["@sig/" & sig][k]
			  if sig is "draw" then gdDrawSigAdd n
			end gdNConnect""");
		h("""
			-- A node drawn by what its draw signal calls (its draw_… into its own pool)
			on gdDrawSigAdd n
			  global gdDrawSigs, gdDrawWanted
			  if not ((return & gdDrawSigs) contains (return & n & return)) then put n & return after gdDrawSigs
			  put true into gdDrawWanted
			end gdDrawSigAdd""");
		h("""
			on gdDrawSignals
			  global gdDrawSigs, gdObjects
			  put empty into keep
			  repeat for each line o in gdDrawSigs
			    if o is empty then next repeat
			    if char 1 of o is "@" and gdObjects[o]["@class"] is empty then next repeat
			    put o & return after keep
			    gdDrawUse o
			    -- (a node not shown draws nothing: what it drew is hidden)
			    if char 1 of o is not "@" or gdNVisibleInTree(o) then gdNEmit o, "draw"
			    gdDrawEnd
			  end repeat
			  put keep into gdDrawSigs
			end gdDrawSignals""");
		h("""
			function gdNConnected n, sig, c
			  global gdObjects
			  put gdObjects[n]["@sig/" & sig] into cs
			  if cs is not an array then return false
			  repeat with i = 0 to the number of elements of cs - 1
			    if gdCallSame(cs[i], c) then return true
			  end repeat
			  return false
			end gdNConnected""");
		h("""
			-- Two callables the same: the same handler, for the same node, with the same values bound
			function gdCallSame a, b
			  if a is not an array or b is not an array then return a is b
			  if a["f"] is not b["f"] or a["s"] is not b["s"] or a["n"] is not b["n"] then return false
			  repeat with i = 1 to a["n"]
			    if a[i] is not b[i] then return false
			  end repeat
			  return true
			end gdCallSame""");
		h("""
			on gdNDisconnect n, sig, c
			  global gdObjects
			  put gdObjects[n]["@sig/" & sig] into cs
			  if cs is not an array then exit gdNDisconnect
			  put empty into r
			  put 0 into k
			  repeat with i = 0 to the number of elements of cs - 1
			    if not gdCallSame(cs[i], c) then
			      put cs[i] into r[k]
			      add 1 to k
			    end if
			  end repeat
			  put r into gdObjects[n]["@sig/" & sig]
			end gdNDisconnect""");
		h("""
			-- A node's signal: what is connected to it is called with the values the signal has
			on gdNEmit n, sig, a1, a2, a3
			  global gdObjects
			  if n is empty then exit gdNEmit
			  -- (the awaits on it go on once, after what is connected)
			  put gdObjects[n]["@wait/" & sig] into ws
			  if ws is an array then put empty into gdObjects[n]["@wait/" & sig]
			  put gdObjects[n]["@sig/" & sig] into cs
			  put gdObjects[n]["@once/" & sig] into os
			  if os is an array then
			    put empty into gdObjects[n]["@once/" & sig]
			    if cs is an array then put the number of elements of cs into k
			    else put 0 into k
			    repeat with i = 0 to the number of elements of os - 1
			      put os[i] into cs[k + i]
			    end repeat
			  end if
			  if cs is an array then
			    repeat with i = 0 to the number of elements of cs - 1
			      try
			        if the paramCount < 3 then get gdCall(cs[i])
			        else if the paramCount < 4 then get gdCall(cs[i], a1)
			        else if the paramCount < 5 then get gdCall(cs[i], a1, a2)
			        else get gdCall(cs[i], a1, a2, a3)
			      catch gdErr
			        gdFailed sig, gdErr
			      end try
			    end repeat
			  end if
			  if ws is an array then
			    repeat with i = 0 to the number of elements of ws - 1
			      try
			        gdResume ws[i]
			      catch gdErr
			        gdFailed sig, gdErr
			      end try
			    end repeat
			  end if
			end gdNEmit""");
		h("""
			-- f.bind(a, b): the handler with values to give it after the call's own
			function gdBindSelf h, o
			  put h into c["f"]
			  put 0 into c["n"]
			  put o into c["s"]
			  return c
			end gdBindSelf""");
		h("""
			function gdBindArgs f
			  if f is an array then
			    put f into c
			  else
			    put empty into c
			    put f into c["f"]
			    put 0 into c["n"]
			  end if
			  repeat with i = 2 to the paramCount
			    add 1 to c["n"]
			    put param(i) into c[c["n"]]
			  end repeat
			  return c
			end gdBindArgs""");
		h("""
			function gdCallBound c, n, a1, a2, a3, a4
			  if c["s"] is not empty then
			    -- (an instance's method: the object first, then the call's values and the bound ones)
			    put a1 into y[1]
			    put a2 into y[2]
			    put a3 into y[3]
			    repeat with i = 1 to c["n"]
			      put c[i] into y[n + i]
			    end repeat
			    return gdCall(c["f"], c["s"], y[1], y[2], y[3])
			  end if
			  put a1 into x[1]
			  put a2 into x[2]
			  put a3 into x[3]
			  put a4 into x[4]
			  repeat with i = 1 to c["n"]
			    put c[i] into x[n + i]
			  end repeat
			  if c["f"] is "gdNFree" then
			    gdNFree x[1]
			    return empty
			  end if
			  return gdCall(c["f"], x[1], x[2], x[3], x[4])
			end gdCallBound""");
		// ---- CPUParticles2D (GODOT-NODES-SPEC-ja.md §9.3): a spawned emitter2D in the card's sprite layer; what it emits, how fast,
		// how they move, grow and change colour as near as the emitter's settings come; Gradient: its points' offsets and colours
		h("""
			on gdPartList o
			  global gdParticles
			  put o & return after gdParticles
			end gdPartList""");
		h("""
			on gdUiEmitter n, v, a
			  global gdObjects
			  put gdObjects[n]["@emitter"] into e
			  put gdNXf(n) into m
			  put item 5 of m & "," & item 6 of m into lc
			  if e is empty then
			    if not v then exit gdUiEmitter
			    spawn emitter2D at lc
			    put last word of it into e
			    put e into gdObjects[n]["@emitter"]
			    put empty into gdObjects[n]["@emLook"]
			    put empty into gdObjects[n]["@emOn"]
			    put lc into gdObjects[n]["@emAt"]
			    set the deleteWhenDone of emitter2D id e to false
			    set the emitRate of emitter2D id e to 0
			    if gdObjects[n]["@depth"] is not empty then set the depth of emitter2D id e to gdObjects[n]["@depth"]
			  end if
			  if (the visible of emitter2D id e) is not v then set the visible of emitter2D id e to v
			  put gdPartProps(n, m, a) into lk
			  if lk is not gdObjects[n]["@emLook"] then
			    set the properties of emitter2D id e to lk
			    put lk into gdObjects[n]["@emLook"]
			  end if
			  if lc is not gdObjects[n]["@emAt"] then
			    set the loc of emitter2D id e to lc
			    put lc into gdObjects[n]["@emAt"]
			  end if
			  gdPartEmit n
			end gdUiEmitter""");
		h("""
			-- The emitter's settings ("name: value" lines) for the node: m its transform, a its opacity
			function gdPartProps n, m, a
			  global gdObjects
			  put gdObjects[n]["lifetime"] into lt
			  if lt is not a number or lt <= 0 then put 1 into lt
			  put min(1, max(0, gdObjects[n]["lifetime_randomness"])) into lr
			  if lr > 0 then put "lifetime: " & max(0.01, lt * (1 - lr)) & "," & lt into r
			  else put "lifetime: " & lt into r
			  put gdObjects[n]["initial_velocity_min"] + 0 into v0
			  put max(v0, gdObjects[n]["initial_velocity_max"] + 0) into v1
			  put return & "speed: " & v0 & "," & v1 after r
			  put gdObjects[n]["direction"] into dv
			  put gdAtan2(item 2 of dv, item 1 of dv) + gdAtan2(item 2 of m, item 1 of m) into an
			  put return & "direction: " & round(an * 180 / pi * 100) / 100 after r
			  put return & "spread: " & min(360, max(0, gdObjects[n]["spread"] * 2)) after r
			  put gdObjects[n]["gravity"] into gv
			  put return & "gravity: " & (item 1 of gv + 0) & "," & (item 2 of gv + 0) after r
			  -- (Godot's damping takes so much speed off each second: the drag that leaves a tenth of the speed by then)
			  put (gdObjects[n]["damping_min"] + gdObjects[n]["damping_max"]) / 2 into dm
			  put (v0 + v1) / 2 into vm
			  put 0 into dg
			  if dm > 0 and vm > 0 then put min(0.99, 1 - 0.1 ^ (dm / vm)) into dg
			  put return & "drag: " & dg after r
			  -- (the size: the texture's width, or Godot's 1-pixel square, times the scale)
			  put sqrt(item 1 of m * item 1 of m + item 2 of m * item 2 of m) into sx
			  put (gdObjects[n]["scale_amount_min"] + gdObjects[n]["scale_amount_max"]) / 2 * sx into sc
			  put gdObjects[n]["texture"] into t
			  put empty into ic
			  if t is not empty then
			    put gdTexPath(t) into p
			    if p is not empty then put gdPictureIcon(p) into ic
			  end if
			  if ic is not empty then
			    put return & "particle: " & item 1 of ic after r
			    put return & "size: " & max(0.5, item 1 of gdPictureSize(p) * sc) after r
			  else
			    put return & "particle: square" after r
			    put return & "size: " & max(0.5, sc) after r
			  end if
			  put return & "tint: true" after r
			  -- (the colours: the ramp's (up to 8 stops) times the color, their alpha the opacity)
			  put gdObjects[n]["color"] into c0
			  if c0 is empty then put "1,1,1,1" into c0
			  if item 4 of c0 is empty then put 1 into item 4 of c0
			  put gdObjects[n]["color_ramp"] into g
			  if g is not empty then put gdGradStops(g) into cs
			  else put "1,1,1,1" into cs
			  put empty into cl
			  put empty into op
			  repeat for each line c in cs
			    if item 4 of c is empty then put 1 into item 4 of c
			    put round(255 * min(1, max(0, item 1 of c * item 1 of c0))) & "," & round(255 * min(1, max(0, item 2 of c * item 2 of c0))) & "," & round(255 * min(1, max(0, item 3 of c * item 3 of c0))) into k
			    if cl is empty then put k into cl
			    else put "," & k after cl
			    put round(100 * min(1, max(0, item 4 of c * item 4 of c0 * a))) into k
			    if op is empty then put k into op
			    else put "," & k after op
			  end repeat
			  put return & "color: " & cl & return & "opacity: " & op after r
			  put gdObjects[n]["angular_velocity_min"] + 0 into s0
			  put return & "spin: " & s0 & "," & max(s0, gdObjects[n]["angular_velocity_max"] + 0) after r
			  put gdObjects[n]["emission_shape"] + 0 into es
			  if es is 1 or es is 2 then put return & "emitShape: circle " & (gdObjects[n]["emission_sphere_radius"] * sx) after r
			  else if es is 3 then put return & "emitShape: rect " & (2 * item 1 of gdObjects[n]["emission_rect_extents"] * sx) & "," & (2 * item 2 of gdObjects[n]["emission_rect_extents"] * sx) after r
			  else put return & "emitShape: point" after r
			  if gdObjects[n]["local_coords"] is true then put return & "space: local" after r
			  else put return & "space: stage" after r
			  put return & "maxParticles: " & max(1, min(2000, gdObjects[n]["amount"] * 2)) after r
			  -- (a scene's particles as the import made them look, while their texture is the scene's: gdPartLook)
			  if gdObjects[n]["@emLike"] is not empty and t is gdObjects[n]["@emTex"] then put return & gdObjects[n]["@emLike"] after r
			  return r
			end gdPartProps""");
		h("""
			-- The look of the emitter2D id e the import made of the node k (its sheet's first frame, its size and colours over its
			-- life, added light): the node's own while it plays
			on gdPartLook k, e
			  global gdNodes, gdObjects
			  put gdNodes[k] into n
			  if n is empty or not (there is an emitter2D id e) then exit gdPartLook
			  put empty into r
			  repeat for each item p in "particle,size,color,opacity,tint,blend,spin,angle"
			    do "put the " & p & " of emitter2D id " & e & " into v"
			    put return & p & ": " & v after r
			  end repeat
			  delete char 1 of r
			  put r into gdObjects[n]["@emLike"]
			  put gdObjects[n]["texture"] into gdObjects[n]["@emTex"]
			end gdPartLook""");
		h("""
			-- emitting set true: all at once (a one-shot with explosiveness), else amount over each lifetime; set false: no more
			on gdPartEmit n
			  global gdObjects
			  put gdObjects[n]["@emitter"] into e
			  if e is empty then exit gdPartEmit
			  put max(1, gdObjects[n]["amount"]) into am
			  put gdObjects[n]["lifetime"] into lt
			  if lt is not a number or lt <= 0 then put 1 into lt
			  if gdObjects[n]["emitting"] is true then
			    if gdObjects[n]["@emOn"] is true then exit gdPartEmit
			    put true into gdObjects[n]["@emOn"]
			    put 0 into gdObjects[n]["@emT"]
			    put empty into gdObjects[n]["@emFin"]
			    if gdObjects[n]["one_shot"] is true and gdObjects[n]["explosiveness"] >= 0.9 then
			      emit am from emitter2D id e
			    else
			      set the emitRate of emitter2D id e to am / lt
			      if gdObjects[n]["one_shot"] is true then set the duration of emitter2D id e to lt
			      else set the duration of emitter2D id e to 0
			      start emitter2D id e
			    end if
			  else if gdObjects[n]["@emOn"] is true then
			    put false into gdObjects[n]["@emOn"]
			    set the emitRate of emitter2D id e to 0
			    stop emitter2D id e
			    put true into gdObjects[n]["@emFin"]
			  end if
			end gdPartEmit""");
		h("""
			-- Each frame: a one-shot stops emitting after its lifetime; finished when the last particle is gone
			on gdPartStep dt
			  global gdParticles, gdObjects
			  if gdParticles is empty then exit gdPartStep
			  put gdParticles into ps
			  put empty into gdParticles
			  repeat for each line n in ps
			    if n is empty or gdObjects[n]["@class"] is empty then next repeat
			    put n & return after gdParticles
			    put gdObjects[n]["@emitter"] into e
			    if e is empty then next repeat
			    if gdObjects[n]["@emOn"] is true and gdObjects[n]["one_shot"] is true then
			      add dt * gdObjects[n]["speed_scale"] to gdObjects[n]["@emT"]
			      if gdObjects[n]["@emT"] >= gdObjects[n]["lifetime"] then
			        put false into gdObjects[n]["emitting"]
			        put false into gdObjects[n]["@emOn"]
			        set the emitRate of emitter2D id e to 0
			        put true into gdObjects[n]["@emFin"]
			      end if
			    end if
			    if gdObjects[n]["@emFin"] is true then
			      if the particleCount of emitter2D id e is 0 then
			        put false into gdObjects[n]["@emFin"]
			        gdNEmit n, "finished"
			      end if
			    end if
			  end repeat
			end gdPartStep""");
		h("""
			-- restart(): emitting again from the start
			on gdPartRestart n
			  global gdObjects
			  if n is empty or gdObjects[n]["@class"] is empty then exit gdPartRestart
			  put true into gdObjects[n]["emitting"]
			  put false into gdObjects[n]["@emOn"]
			  gdNTouch n
			  gdPartEmit n
			end gdPartRestart""");
		h("""
			-- Gradient.new(): black at 0 to white at 1, as Godot's
			function gdGradNew
			  global gdObjects, gdObjectCount
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into g
			  put "Gradient" into gdObjects[g]["@class"]
			  put 0 into gdObjects[g]["offsets"][0]
			  put 1 into gdObjects[g]["offsets"][1]
			  put "0,0,0,1" into gdObjects[g]["colors"][0]
			  put "1,1,1,1" into gdObjects[g]["colors"][1]
			  return g
			end gdGradNew""");
		h("""
			-- set_color(i, c), set_offset(i, o): k colors or offsets
			on gdGradSet g, k, i, v
			  global gdObjects
			  if g is empty then exit gdGradSet
			  put v into gdObjects[g][k][i]
			end gdGradSet""");
		h("""
			function gdGradGet g, k, i
			  global gdObjects
			  if g is empty then return empty
			  return gdObjects[g][k][i]
			end gdGradGet""");
		h("""
			-- add_point(o, c): in its place by offset
			on gdGradAdd g, o, c
			  global gdObjects
			  if g is empty then exit gdGradAdd
			  put gdObjects[g]["offsets"] into os
			  put gdObjects[g]["colors"] into cs
			  put gdLen(os) into n
			  put n into at
			  repeat with i = 0 to n - 1
			    if os[i] > o then
			      put i into at
			      exit repeat
			    end if
			  end repeat
			  repeat with i = n down to at + 1
			    put os[i - 1] into os[i]
			    put cs[i - 1] into cs[i]
			  end repeat
			  put o into os[at]
			  put c into cs[at]
			  put os into gdObjects[g]["offsets"]
			  put cs into gdObjects[g]["colors"]
			end gdGradAdd""");
		h("""
			on gdGradRemove g, i
			  global gdObjects
			  if g is empty then exit gdGradRemove
			  put gdObjects[g]["offsets"] into os
			  put gdObjects[g]["colors"] into cs
			  put gdLen(os) into n
			  put empty into o2
			  put empty into c2
			  put 0 into j
			  repeat with k = 0 to n - 1
			    if k is not i then
			      put os[k] into o2[j]
			      put cs[k] into c2[j]
			      add 1 to j
			    end if
			  end repeat
			  put o2 into gdObjects[g]["offsets"]
			  put c2 into gdObjects[g]["colors"]
			end gdGradRemove""");
		h("""
			-- The colour at x (0-1): between the points round it
			function gdGradSample g, x
			  global gdObjects
			  put gdObjects[g]["offsets"] into os
			  put gdObjects[g]["colors"] into cs
			  put gdLen(cs) into n
			  if n is 0 then return "1,1,1,1"
			  -- (colors set without offsets: spread evenly)
			  if gdLen(os) is not n then
			    put empty into os
			    repeat with i = 0 to n - 1
			      if n is 1 then put 0 into os[i]
			      else put i / (n - 1) into os[i]
			    end repeat
			  end if
			  if x <= os[0] then return cs[0]
			  repeat with i = 1 to n - 1
			    if x <= os[i] then
			      put os[i] - os[i - 1] into w
			      if w <= 0 then return cs[i]
			      return gdTwLerp(cs[i - 1], cs[i], (x - os[i - 1]) / w)
			    end if
			  end repeat
			  return cs[n - 1]
			end gdGradSample""");
		h("""
			-- An emitter's colour stops from a gradient (lines of r,g,b,a): its two ends, or eight even samples
			function gdGradStops g
			  global gdObjects
			  put gdObjects[g]["colors"] into cs
			  put gdLen(cs) into n
			  if n is 0 then return "1,1,1,1"
			  if n is 1 then return cs[0]
			  put gdObjects[g]["offsets"] into os
			  if n is 2 and os[0] = 0 and os[1] = 1 then return cs[0] & return & cs[1]
			  put empty into r
			  repeat with i = 0 to 7
			    put gdGradSample(g, i / 7) & return after r
			  end repeat
			  return r
			end gdGradStops""");
		// ---- timers and await (GODOT-NODES-SPEC-ja.md §9.4): get_tree().create_timer(t) and Timer nodes counted down by gdTimerStep;
		// an await keeps the handler of the function's rest (gdKMake: its name, the object, the locals) till what it waits for comes
		h("""
			function gdTimerNew t
			  global gdObjects, gdObjectCount
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into m
			  put "SceneTreeTimer" into gdObjects[m]["@class"]
			  put t into gdObjects[m]["time_left"]
			  put true into gdObjects[m]["one_shot"]
			  put true into gdObjects[m]["@run"]
			  gdTimerList m
			  return m
			end gdTimerNew""");
		h("""
			on gdTimerList m
			  global gdObjects, gdTimers
			  if gdObjects[m]["@listed"] is true then exit gdTimerList
			  put true into gdObjects[m]["@listed"]
			  put m & return after gdTimers
			end gdTimerList""");
		h("""
			-- A Timer's start(t): t seconds (its wait_time when t is not more than 0)
			on gdTimerStart m, t
			  global gdObjects
			  if m is empty or gdObjects[m]["@class"] is empty then exit gdTimerStart
			  if t > 0 then put t into gdObjects[m]["wait_time"]
			  put gdObjects[m]["wait_time"] into gdObjects[m]["time_left"]
			  put true into gdObjects[m]["@run"]
			  put empty into gdObjects[m]["@auto"]
			  gdTimerList m
			end gdTimerStart""");
		h("""
			on gdTimerStop m
			  global gdObjects
			  if m is empty or gdObjects[m]["@class"] is empty then exit gdTimerStop
			  put false into gdObjects[m]["@run"]
			  put 0 into gdObjects[m]["time_left"]
			end gdTimerStop""");
		h("""
			-- Each frame: the running timers on by dt; at 0 their timeout (and the await on it)
			on gdTimerStep dt
			  global gdTimers, gdObjects
			  if gdTimers is empty then exit gdTimerStep
			  put gdTimers into ts
			  put empty into gdTimers
			  repeat for each line m in ts
			    if m is empty then next repeat
			    if gdObjects[m]["@class"] is empty then next repeat
			    -- (a Timer made with autostart starts when it is put in the tree)
			    if gdObjects[m]["@auto"] is true then
			      if gdObjects[m]["@parent"] is empty then
			        put m & return after gdTimers
			        next repeat
			      end if
			      put empty into gdObjects[m]["@auto"]
			      if gdObjects[m]["autostart"] is true and gdObjects[m]["@run"] is not true then
			        put gdObjects[m]["wait_time"] into gdObjects[m]["time_left"]
			        put true into gdObjects[m]["@run"]
			      end if
			    end if
			    if gdObjects[m]["@run"] is not true then
			      put false into gdObjects[m]["@listed"]
			      next repeat
			    end if
			    if gdObjects[m]["paused"] is true then
			      put m & return after gdTimers
			      next repeat
			    end if
			    subtract dt from gdObjects[m]["time_left"]
			    if gdObjects[m]["time_left"] > 0 then
			      put m & return after gdTimers
			      next repeat
			    end if
			    if gdObjects[m]["one_shot"] is true then
			      put false into gdObjects[m]["@run"]
			      put 0 into gdObjects[m]["time_left"]
			      put false into gdObjects[m]["@listed"]
			    else
			      add max(0.001, gdObjects[m]["wait_time"]) to gdObjects[m]["time_left"]
			      if gdObjects[m]["time_left"] <= 0 then put gdObjects[m]["wait_time"] into gdObjects[m]["time_left"]
			      put m & return after gdTimers
			    end if
			    put gdObjects[m]["@k"] into k
			    put empty into gdObjects[m]["@k"]
			    gdNEmit m, "timeout"
			    if k is an array then
			      try
			        gdResume k
			      catch gdErr
			        gdFailed "await", gdErr
			      end try
			    end if
			    -- (a SceneTreeTimer is forgotten once it has run out)
			    if gdObjects[m]["@class"] is "SceneTreeTimer" and gdObjects[m]["@run"] is not true then put empty into gdObjects[m]
			  end repeat
			end gdTimerStep""");
		h("""
			-- The rest of a function after an await: its handler, the object it is of (empty: none), the locals' values
			function gdKMake h, o
			  put h into k["h"]
			  put o into k["o"]
			  put the paramCount - 2 into k["n"]
			  repeat with i = 3 to the paramCount
			    put param(i) into k[i - 2]
			  end repeat
			  return k
			end gdKMake""");
		h("""
			-- await get_tree().create_timer(t).timeout, await get_tree().process_frame (t 0: the next frame)
			on gdAwaitTime t, k
			  global gdObjects
			  put gdTimerNew(t) into m
			  put k into gdObjects[m]["@k"]
			end gdAwaitTime""");
		h("""
			-- await on a signal of a node, a tween or a timer: once, the next time it is sent (never when n is empty, as Godot's)
			on gdAwaitSig n, sig, k
			  global gdObjects
			  if n is empty then exit gdAwaitSig
			  put gdObjects[n]["@wait/" & sig] into ws
			  if ws is an array then put the number of elements of ws into i else put 0 into i
			  put k into gdObjects[n]["@wait/" & sig][i]
			end gdAwaitSig""");
		h("""
			-- After the call of a function that waits: when it did not take the waiter, the rest goes on now
			on gdAwaitCalled
			  global gdAwaitK
			  if gdAwaitK is not an array then exit gdAwaitCalled
			  put gdAwaitK into k
			  put empty into gdAwaitK
			  gdResume k
			end gdAwaitCalled""");
		h("""
			-- A function that an await f() waits for has ended: the waiter goes on
			on gdAwaitDone k
			  if k is an array then gdResume k
			end gdAwaitDone""");
		// ---- tweens (GODOT-NODES-SPEC-ja.md §9.4): a tween is steps of tweeners ("s/i": the step of tweener i), run each frame by
		// gdTweenStep; "k/i" the kind (p property, i interval, c callback, m method), the time left over goes to the next step
		h("""
			function gdTweenNew o
			  global gdObjects, gdObjectCount, gdTweens
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into t
			  put "Tween" into gdObjects[t]["@class"]
			  put o into gdObjects[t]["@owner"]
			  put true into gdObjects[t]["@run"]
			  put true into gdObjects[t]["@valid"]
			  put false into gdObjects[t]["@par"]
			  put 1 into gdObjects[t]["@loops"]
			  put 0 into gdObjects[t]["@done"]
			  put 0 into gdObjects[t]["@trans"]
			  put 2 into gdObjects[t]["@ease"]
			  put 1 into gdObjects[t]["@speed"]
			  put 0 into gdObjects[t]["@n"]
			  put 0 into gdObjects[t]["@steps"]
			  put 1 into gdObjects[t]["@cur"]
			  put 0 into gdObjects[t]["@t"]
			  put t & return after gdTweens
			  return t
			end gdTweenNew""");
		h("""
			-- A new tweener of tween t: in the step now (parallel) or a new one
			function gdTwAdd t, k
			  global gdObjects
			  if t is empty or gdObjects[t]["@valid"] is not true then return empty
			  add 1 to gdObjects[t]["@n"]
			  put gdObjects[t]["@n"] into i
			  put gdObjects[t]["@next"] into nx
			  put empty into gdObjects[t]["@next"]
			  if gdObjects[t]["@steps"] is 0 or nx is "chain" or (nx is not "par" and gdObjects[t]["@par"] is not true) then add 1 to gdObjects[t]["@steps"]
			  put gdObjects[t]["@steps"] into gdObjects[t]["s/" & i]
			  put k into gdObjects[t]["k/" & i]
			  put gdObjects[t]["@trans"] into gdObjects[t]["tr/" & i]
			  put gdObjects[t]["@ease"] into gdObjects[t]["e/" & i]
			  put 0 into gdObjects[t]["dl/" & i]
			  put 0 into gdObjects[t]["d/" & i]
			  return i
			end gdTwAdd""");
		h("""
			function gdTwProp t, o, p, v, d
			  global gdObjects
			  put gdTwAdd(t, "p") into i
			  if i is empty then return empty
			  put o into gdObjects[t]["o/" & i]
			  put p into gdObjects[t]["p/" & i]
			  put v into gdObjects[t]["v/" & i]
			  put d into gdObjects[t]["d/" & i]
			  return t & "|" & i
			end gdTwProp""");
		h("""
			function gdTwInterval t, d
			  global gdObjects
			  put gdTwAdd(t, "i") into i
			  if i is empty then return empty
			  put d into gdObjects[t]["d/" & i]
			  return t & "|" & i
			end gdTwInterval""");
		h("""
			function gdTwCallback t, c
			  global gdObjects
			  put gdTwAdd(t, "c") into i
			  if i is empty then return empty
			  put c into gdObjects[t]["c/" & i]
			  return t & "|" & i
			end gdTwCallback""");
		h("""
			function gdTwMethod t, c, a, b, d
			  global gdObjects
			  put gdTwAdd(t, "m") into i
			  if i is empty then return empty
			  put c into gdObjects[t]["c/" & i]
			  put a into gdObjects[t]["mf/" & i]
			  put b into gdObjects[t]["mt/" & i]
			  put d into gdObjects[t]["d/" & i]
			  return t & "|" & i
			end gdTwMethod""");
		h("""
			-- A tweener's setting (tr trans, e ease, dl delay, f from, r relative): the tweener again
			function gdTwSet w, k, v
			  global gdObjects
			  put offset("|", w) into a
			  if a = 0 then return w
			  put v into gdObjects[char 1 to a - 1 of w][k & "/" & char a + 1 to length(w) of w]
			  return w
			end gdTwSet""");
		h("""
			-- A tween's setting (@par, @next, @loops, @trans, @ease, @speed, @owner): the tween again
			function gdTwOpt t, k, v
			  global gdObjects
			  if t is not empty and gdObjects[t]["@valid"] is true then put v into gdObjects[t][k]
			  return t
			end gdTwOpt""");
		h("""
			function gdTwRunning t
			  global gdObjects
			  if t is empty then return false
			  return gdObjects[t]["@valid"] is true and gdObjects[t]["@run"] is true
			end gdTwRunning""");
		h("""
			function gdTwValid t
			  global gdObjects
			  if t is empty then return false
			  return gdObjects[t]["@valid"] is true
			end gdTwValid""");
		h("""
			on gdTwKill t
			  global gdObjects
			  if t is empty or gdObjects[t]["@valid"] is not true then exit gdTwKill
			  gdTwEnd t, false
			end gdTwKill""");
		h("""
			on gdTwPause t
			  global gdObjects
			  if t is not empty and gdObjects[t]["@valid"] is true then put false into gdObjects[t]["@run"]
			end gdTwPause""");
		h("""
			on gdTwPlay t
			  global gdObjects
			  if t is not empty and gdObjects[t]["@valid"] is true then put true into gdObjects[t]["@run"]
			end gdTwPlay""");
		h("""
			-- stop(): back to its start, not running
			on gdTwStop t
			  global gdObjects
			  if t is empty or gdObjects[t]["@valid"] is not true then exit gdTwStop
			  put false into gdObjects[t]["@run"]
			  put 0 into gdObjects[t]["@done"]
			  gdTwRewind t
			end gdTwStop""");
		h("""
			on gdTwRewind t
			  global gdObjects
			  put 1 into gdObjects[t]["@cur"]
			  put 0 into gdObjects[t]["@t"]
			  repeat with i = 1 to gdObjects[t]["@n"]
			    put empty into gdObjects[t]["fin/" & i]
			    put empty into gdObjects[t]["go/" & i]
			  end repeat
			end gdTwRewind""");
		h("""
			-- The tween over: finished told (when it ran to its end), then forgotten
			on gdTwEnd t, fin
			  global gdObjects
			  put false into gdObjects[t]["@valid"]
			  put false into gdObjects[t]["@run"]
			  if fin then gdNEmit t, "finished"
			  put empty into gdObjects[t]
			end gdTwEnd""");
		h("""
			-- Each frame: the running tweens on by dt (the ones made meanwhile from the next frame)
			on gdTweenStep dt
			  global gdTweens, gdObjects
			  if gdTweens is empty then exit gdTweenStep
			  put gdTweens into ts
			  put the number of lines of ts into n0
			  put empty into keep
			  repeat for each line t in ts
			    if t is empty or gdObjects[t]["@valid"] is not true then next repeat
			    if gdObjects[t]["@run"] is true then gdTwAdvance t, dt * gdObjects[t]["@speed"]
			    if gdObjects[t]["@valid"] is true then put t & return after keep
			  end repeat
			  put the number of lines of gdTweens into n1
			  put empty into more
			  if n1 > n0 then put line n0 + 1 to n1 of gdTweens into more
			  if more is not empty then put more & return after keep
			  put keep into gdTweens
			end gdTweenStep""");
		h("""
			on gdTwAdvance t, dt
			  global gdObjects
			  if t is empty or gdObjects[t]["@valid"] is not true then exit gdTwAdvance
			  put gdObjects[t]["@owner"] into ow
			  if ow is not empty and not gdNValid(ow) then
			    gdTwEnd t, false
			    exit gdTwAdvance
			  end if
			  -- (a tween with nothing in it ends)
			  if gdObjects[t]["@steps"] is 0 then
			    gdTwEnd t, true
			    exit gdTwAdvance
			  end if
			  add dt to gdObjects[t]["@t"]
			  repeat 64 times
			    put gdObjects[t]["@cur"] into s
			    put gdObjects[t]["@t"] into el
			    put true into done
			    put 0 into longest
			    repeat with i = 1 to gdObjects[t]["@n"]
			      if gdObjects[t]["s/" & i] is not s then next repeat
			      put gdObjects[t]["dl/" & i] + 0 into dl
			      put gdObjects[t]["d/" & i] + 0 into d
			      if dl + d > longest then put dl + d into longest
			      put el - dl into lt
			      if lt < 0 then
			        put false into done
			        next repeat
			      end if
			      if gdObjects[t]["fin/" & i] is true then next repeat
			      gdTwRun t, i, lt, d
			      if gdObjects[t]["@valid"] is not true then exit gdTwAdvance
			      if lt < d then put false into done
			    end repeat
			    if not done then exit repeat
			    -- (the step done: the next one with the time left over)
			    put el - longest into gdObjects[t]["@t"]
			    add 1 to gdObjects[t]["@cur"]
			    if gdObjects[t]["@cur"] > gdObjects[t]["@steps"] then
			      add 1 to gdObjects[t]["@done"]
			      if gdObjects[t]["@loops"] > 0 and gdObjects[t]["@done"] >= gdObjects[t]["@loops"] then
			        gdTwEnd t, true
			        exit gdTwAdvance
			      end if
			      gdNEmit t, "loop_finished", gdObjects[t]["@done"]
			      if gdObjects[t]["@valid"] is not true then exit gdTwAdvance
			      put gdObjects[t]["@t"] into left
			      gdTwRewind t
			      put left into gdObjects[t]["@t"]
			    end if
			  end repeat
			end gdTwAdvance""");
		h("""
			-- Tweener i of tween t at lt seconds into it (d long)
			on gdTwRun t, i, lt, d
			  global gdObjects
			  put gdObjects[t]["k/" & i] into k
			  if k is "i" then
			    if lt >= d then put true into gdObjects[t]["fin/" & i]
			    exit gdTwRun
			  end if
			  if k is "c" then
			    put true into gdObjects[t]["fin/" & i]
			    put gdObjects[t]["c/" & i] into c
			    try
			      if c is an array then get gdCallBound(c, 0)
			      else get gdCall(c)
			    catch gdErr
			      gdFailed "tween_callback", gdErr
			    end try
			    exit gdTwRun
			  end if
			  if d <= 0 then put 1 into x
			  else put min(1, lt / d) into x
			  put gdEase(x, gdObjects[t]["tr/" & i], gdObjects[t]["e/" & i]) into y
			  if k is "m" then
			    put gdObjects[t]["c/" & i] into c
			    put gdTwLerp(gdObjects[t]["mf/" & i], gdObjects[t]["mt/" & i], y) into v
			    try
			      if c is an array then get gdCallBound(c, 1, v)
			      else get gdCall(c, v)
			    catch gdErr
			      gdFailed "tween_method", gdErr
			    end try
			  else
			    put gdObjects[t]["o/" & i] into o
			    if not gdNValid(o) then
			      gdTwEnd t, false
			      exit gdTwRun
			    end if
			    put gdObjects[t]["p/" & i] into p
			    if gdObjects[t]["go/" & i] is not true then
			      -- (begun: the value it starts from, now or from(), and where it ends)
			      put true into gdObjects[t]["go/" & i]
			      put gdObjects[t]["f/" & i] into a
			      if a is empty then put gdTwGet(o, p) into a
			      put a into gdObjects[t]["sv/" & i]
			      put gdObjects[t]["v/" & i] into b
			      if gdObjects[t]["r/" & i] is true then put gdAdd(a, b) into b
			      put b into gdObjects[t]["ev/" & i]
			    end if
			    if x >= 1 then gdTwPut o, p, gdObjects[t]["ev/" & i]
			    else gdTwPut o, p, gdTwLerp(gdObjects[t]["sv/" & i], gdObjects[t]["ev/" & i], y)
			  end if
			  if x >= 1 then put true into gdObjects[t]["fin/" & i]
			end gdTwRun""");
		h("""
			-- A property of a node by its path ("modulate:a", "position:y"), and set so
			function gdTwGet o, p
			  put offset(":", p) into a
			  if a = 0 then return gdNGet(o, p)
			  put char 1 to a - 1 of p into b
			  put char a + 1 to length(p) of p into q
			  put gdTwItem(q) into j
			  put gdTwBase(o, b) into w
			  return item j of w
			end gdTwGet""");
		h("""
			on gdTwPut o, p, v
			  put offset(":", p) into a
			  if a = 0 then
			    gdNSet o, p, v
			    exit gdTwPut
			  end if
			  put char 1 to a - 1 of p into b
			  put char a + 1 to length(p) of p into q
			  put gdTwItem(q) into j
			  put gdTwBase(o, b) into w
			  put v into item j of w
			  gdNSet o, b, w
			end gdTwPut""");
		h("""
			function gdTwBase o, b
			  put gdNGet(o, b) into w
			  if w is not empty then return w
			  if b contains "modulate" or b is "color" then return "1,1,1,1"
			  if b is "scale" then return "1,1"
			  return "0,0"
			end gdTwBase""");
		h("""
			function gdTwItem s
			  if s is "x" or s is "r" or s is "width" then return 1
			  if s is "y" or s is "g" or s is "height" then return 2
			  if s is "z" or s is "b" then return 3
			  return 4
			end gdTwItem""");
		h("""
			-- Between a and b (numbers, vectors, colours) at y (0-1)
			function gdTwLerp a, b, y
			  if b contains "," then
			    put empty into r
			    repeat with j = 1 to the number of items of b
			      put item j of a into x
			      if x is empty or x is not a number then put item j of b into x
			      put x + (item j of b - x) * y into item j of r
			    end repeat
			    return r
			  end if
			  if a is empty then put 0 into a
			  if a is a number and b is a number then return a + (b - a) * y
			  if y >= 1 then return b
			  return a
			end gdTwLerp""");
		h("""
			-- Godot's easing: trans (0 linear, 1 sine, 2 quint, 3 quart, 4 quad, 5 expo, 6 elastic, 7 cubic, 8 circ, 9 bounce, 10 back,
			-- 11 spring), ease (0 in, 1 out, 2 in-out, 3 out-in)
			function gdEase x, tr, e
			  if tr is empty or tr = 0 then return x
			  if e is empty then put 2 into e
			  if e = 0 then return gdEaseIn(x, tr)
			  if e = 1 then return 1 - gdEaseIn(1 - x, tr)
			  if e = 2 then
			    if x < 0.5 then return gdEaseIn(x * 2, tr) / 2
			    return 1 - gdEaseIn(2 - x * 2, tr) / 2
			  end if
			  if x < 0.5 then return (1 - gdEaseIn(1 - x * 2, tr)) / 2
			  return 0.5 + gdEaseIn(x * 2 - 1, tr) / 2
			end gdEase""");
		h("""
			function gdEaseIn x, tr
			  if x <= 0 then return 0
			  if x >= 1 then return 1
			  if tr = 1 then return 1 - cos(x * pi / 2)
			  if tr = 2 then return x ^ 5
			  if tr = 3 then return x ^ 4
			  if tr = 4 then return x ^ 2
			  if tr = 5 then return 2 ^ (10 * (x - 1)) - 0.001
			  if tr = 6 then return -(2 ^ (10 * (x - 1)) * sin((x - 1 - 0.075) * 2 * pi / 0.3))
			  if tr = 7 then return x ^ 3
			  if tr = 8 then return 1 - sqrt(1 - x * x)
			  if tr = 9 then return 1 - gdBounceOut(1 - x)
			  if tr = 10 then return x * x * (2.70158 * x - 1.70158)
			  if tr = 11 then
			    put x into s
			    put 1 - x into u
			    return 1 - (sin(u * pi * (0.2 + 2.5 * u * u * u)) * s ^ 2.2 + u) * (1 + 1.2 * s)
			  end if
			  return x
			end gdEaseIn""");
		h("""
			function gdBounceOut x
			  if x < 1 / 2.75 then return 7.5625 * x * x
			  if x < 2 / 2.75 then
			    subtract 1.5 / 2.75 from x
			    return 7.5625 * x * x + 0.75
			  end if
			  if x < 2.5 / 2.75 then
			    subtract 2.25 / 2.75 from x
			    return 7.5625 * x * x + 0.9375
			  end if
			  subtract 2.625 / 2.75 from x
			  return 7.5625 * x * x + 0.984375
			end gdBounceOut""");
		// ---- theme items: the node's own, its and its parents' themes, Godot's own
		h("""
			function gdThemeNew
			  global gdObjects, gdObjectCount
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into o
			  put "Theme" into gdObjects[o]["@class"]
			  return o
			end gdThemeNew""");
		h("""
			on gdThemeSet t, kind, nm, ty, v
			  global gdObjects
			  if t is empty then exit gdThemeSet
			  put v into gdObjects[t][ty & "/" & kind & "/" & nm]
			  gdUiTouchAll
			end gdThemeSet""");
		h("""
			function gdThemeGet t, kind, nm, ty
			  global gdObjects
			  return gdObjects[t][ty & "/" & kind & "/" & nm]
			end gdThemeGet""");
		h("""
			function gdUiTheme n, kind, nm, ty
			  global gdObjects
			  put gdObjects[n]["@" & kind & "/" & nm] into v
			  if v is not empty then return v
			  put n into a
			  repeat 64 times
			    put gdObjects[a]["theme"] into t
			    if t is not empty then
			      put gdObjects[t][ty & "/" & kind & "/" & nm] into v
			      if v is not empty then return v
			      if kind is "fonts" and gdObjects[t]["default_font"] is not empty then return gdObjects[t]["default_font"]
			      if kind is "font_sizes" and gdObjects[t]["default_font_size"] is a number then return gdObjects[t]["default_font_size"]
			    end if
			    put gdObjects[a]["@parent"] into a
			    if a is empty then exit repeat
			  end repeat
			  return gdUiDefault(kind, nm, ty)
			end gdUiTheme""");
		h("""
			-- Godot 4's own theme (what a game's theme does not say)
			function gdUiDefault kind, nm, ty
			  global gdUiDefStyles
			  if kind is "font_sizes" then return 16
			  if kind is "constants" then
			    if nm contains "separation" then return 4
			    if nm is "line_spacing" then return 3
			    return 0
			  end if
			  if kind is "colors" then
			    if ty is "Label" then
			      if nm is "font_shadow_color" then return "0,0,0,0"
			      return "1,1,1,1"
			    end if
			    if nm is "font_disabled_color" then return "0.875,0.875,0.875,0.5"
			    if nm is "font_color" or nm is "font_uneditable_color" then return "0.875,0.875,0.875,1"
			    if nm is "font_placeholder_color" then return "0.875,0.875,0.875,0.6"
			    return "0.95,0.95,0.95,1"
			  end if
			  if kind is not "styles" then return empty
			  put ty & "/" & nm into k
			  if gdUiDefStyles[k] is empty then
			    put gdStyleNew() into s
			    put "0.1,0.1,0.1,0.6" into s["bg_color"]
			    put gdStyleSides(s, "corner_radius_top_left,corner_radius_top_right,corner_radius_bottom_right,corner_radius_bottom_left", 3) into s
			    put gdStyleSides(s, "content_margin_left,content_margin_top,content_margin_right,content_margin_bottom", 4) into s
			    if nm is "hover" then put "0.225,0.225,0.225,0.6" into s["bg_color"]
			    else if nm is "pressed" then put "0,0,0,0.6" into s["bg_color"]
			    else if nm is "disabled" or nm is "background" then put "0.1,0.1,0.1,0.3" into s["bg_color"]
			    else if nm is "fill" then put "1,1,1,0.4" into s["bg_color"]
			    else if nm is "focus" then
			      put false into s["draw_center"]
			      put "1,1,1,0.75" into s["border_color"]
			      put gdStyleSides(s, "border_width_left,border_width_top,border_width_right,border_width_bottom", 2) into s
			    end if
			    put s into gdUiDefStyles[k]
			  end if
			  return gdUiDefStyles[k]
			end gdUiDefault""");
		h("""
			-- StyleBoxFlat.new(): an array with Godot's first values
			function gdStyleNew
			  put "StyleBoxFlat" into s["@class"]
			  put "0.6,0.6,0.6,1" into s["bg_color"]
			  put "0.8,0.8,0.8,1" into s["border_color"]
			  put true into s["draw_center"]
			  repeat for each item k in "border_width_left,border_width_top,border_width_right,border_width_bottom,corner_radius_top_left,corner_radius_top_right,corner_radius_bottom_right,corner_radius_bottom_left,shadow_size,expand_margin_left,expand_margin_top,expand_margin_right,expand_margin_bottom"
			    put 0 into s[k]
			  end repeat
			  repeat for each item k in "content_margin_left,content_margin_top,content_margin_right,content_margin_bottom"
			    put -1 into s[k]
			  end repeat
			  put "0,0,0,0.6" into s["shadow_color"]
			  put "0,0" into s["shadow_offset"]
			  return s
			end gdStyleNew""");
		h("""
			function gdStyleEmpty
			  put "StyleBoxEmpty" into s["@class"]
			  return s
			end gdStyleEmpty""");
		h("""
			-- set_border_width_all and the like: the same value for each of the keys
			function gdStyleSides s, ks, v
			  repeat for each item k in ks
			    put v into s[k]
			  end repeat
			  return s
			end gdStyleSides""");
		h("""
			-- set_border_width(SIDE_TOP, 2) and the like: a side (left, top, right, bottom) or a corner by its number
			function gdStyleSide s, base, i, v
			  if base is "corner_radius" then put item i + 1 of "top_left,top_right,bottom_right,bottom_left" into w
			  else put item i + 1 of "left,top,right,bottom" into w
			  put v into s[base & "_" & w]
			  return s
			end gdStyleSide""");
		// ---- drawing: the changed nodes placed and drawn at the end of a step
		h("""
			on gdUiSync
			  global gdObjects, gdUiDirty, gdUiRestack, gdUiOrder, gdUiLook, gdUiRemake, gdUiRoots, gdDrawOf, gd3Dirty, gd3Boards, gdUiMinOf
			  if gd3Dirty is not empty or gd3Boards is not empty then gd3Sync
			  if gdUiDirty is empty and gdUiRestack is not true then exit gdUiSync
			  put gdUiDirty into d
			  put empty into gdUiDirty
			  put empty into gdUiLook
			  put empty into gdUiMinOf
			  put empty into seen
			  put empty into na
			  put empty into now
			  put empty into oa
			  repeat for each line n in d
			    if n is empty then next repeat
			    put true into seen[n]
			    -- (a node in a container: what it needs may have changed, the containers round it place their children again)
			    put gdObjects[n]["@parent"] into p
			    repeat 64 times
			      if char 1 of p is not "@" then exit repeat
			      if not (gdObjects[p]["@class"] contains "Container") then exit repeat
			      put true into seen[p]
			      put gdObjects[p]["@parent"] into p
			    end repeat
			  end repeat
			  -- (a node whose parent changed too is placed with it)
			  repeat for each line n in the keys of seen
			    if char 1 of n is not "@" or gdObjects[n]["@class"] is empty then next repeat
			    put gdObjects[n]["@parent"] into p
			    put false into skip
			    repeat 64 times
			      if p is empty or char 1 of p is not "@" then exit repeat
			      if seen[p] is true then
			        put true into skip
			        exit repeat
			      end if
			      put gdObjects[p]["@parent"] into p
			    end repeat
			    if skip or p is empty then next repeat
			    gdUiLayFrom n
			  end repeat
			  if gdUiRestack is true then
			    put false into gdUiRestack
			    put gdUiPaintOrder() into ord
			    -- the first place the drawing order differs from the last (or a node lacks its parts): parts made again from there
			    -- (among the nodes with parts: a sprite, a Node2D moved among them change no part's place; a sprite drawn
			    -- again here when it changed)
			    put 0 into j
			    repeat for each line k in ord
			      if gdDrawOf[k] is not true then
			        put gdUiKinds(k) into kk
			        if kk is "sprite" then
			          -- (a Sprite2D drawn as a shape till now: the shape taken away)
			          if gdObjects[k]["@made"] is "shape" then gdUiDropOwn k
			          if gdUiLook[k] is true or gdObjects[k]["@made"] is empty then
			            gdUiParts k
			            put empty into gdUiLook[k]
			          end if
			          next repeat
			        end if
			        if kk is empty and gdObjects[k]["@made"] is empty then next repeat
			      end if
			      add 1 to j
			      put k into na[j]
			      put true into now[k]
			    end repeat
			    put 0 into m
			    repeat for each line k in gdUiOrder
			      if now[k] is true then
			        add 1 to m
			        put k into oa[m]
			      end if
			    end repeat
			    put j + 1 into at
			    repeat with i = 1 to j
			      put na[i] into k
			      if i > m or oa[i] is not k or gdObjects[k]["@made"] is not gdUiKinds(k) or gdUiRemake[k] is true then
			        put i into at
			        exit repeat
			      end if
			    end repeat
			    -- (a scene's root drew more: everything over it made again)
			    repeat for each line r in gdUiRoots
			      if gdUiRemake[r] is true then put 1 into at
			    end repeat
			    put empty into gdUiRemake
			    repeat with i = 1 to at - 1
			      if gdUiLook[na[i]] is true and char 1 of na[i] is "@" then gdUiParts na[i]
			    end repeat
			    repeat with i = at to j
			      put na[i] into k
			      if char 1 of k is not "@" then
			        -- (a scene's root: its drawing made again in its place)
			        if gdDrawOf[k] is true then gdDrawRemake k
			        next repeat
			      end if
			      if gdObjects[k]["@made"] is not empty then gdUiDropOwn k
			      gdUiParts k
			      if gdDrawOf[k] is true then gdDrawRemake k
			    end repeat
			    put ord into gdUiOrder
			    gdUiSpriteLayer ord
			  else
			    repeat for each line k in the keys of gdUiLook
			      gdUiParts k
			    end repeat
			  end if
			end gdUiSync""");
		h("""
			-- A changed node placed from its parent's place
			on gdUiLayFrom n
			  global gdObjects
			  put gdObjects[n]["@parent"] into p
			  if char 1 of p is "@" then
			    put gdObjects[p]["@g"] into g
			    if g is empty then exit gdUiLayFrom
			    put gdObjects[p]["size"] into z
			    gdUiLay n, item 1 of g, item 2 of g, item 1 of z, item 2 of z, gdObjects[p]["@gv"], gdObjects[p]["@ga"], gdObjects[p]["@gs"], gdObjects[p]["@gz"]
			  else
			    put gdUiSceneRect(p) into g
			    gdUiLay n, item 1 of g, item 2 of g, item 3 of g, item 4 of g, gdGetVisible(p) is not false, 1, 1, 0
			  end if
			end gdUiLayFrom""");
		h("""
			-- A node's place on the card (and its descendants'): parent at px,py (scale ps), pw × ph big
			on gdUiLay n, px, py, pw, ph, pv, pa, ps, pz
			  global gdObjects, gdUiLook, gdUiRestack
			  put gdObjects[n]["position"] into pos
			  put gdObjects[n]["size"] into sz
			  put gdUiMin(n) into mn
			  put max(item 1 of sz, item 1 of mn) into w
			  put max(item 2 of sz, item 2 of mn) into h
			  -- (a control is never smaller than it needs: Godot makes it that big)
			  if w > item 1 of sz or h > item 2 of sz then
			    if gdUiIsControl(n) then put w & "," & h into gdObjects[n]["size"]
			  end if
			  -- (a control of a card's scene: its anchors and offsets in its parent, the screen when its parent is not a control, §9.6)
			  put gdObjects[n]["@anchors"] into anc
			  if anc is not empty then
			    put gdObjects[n]["@offsets"] into ofs
			    put pw into aw
			    put ph into ah
			    put gdObjects[n]["@parent"] into par
			    if char 1 of par is "@" and not gdUiIsControl(par) then
			      put the width of this card into aw
			      put the height of this card into ah
			    end if
			    put aw * item 1 of anc + item 1 of ofs into aleft
			    put ah * item 2 of anc + item 2 of ofs into atop
			    put aw * item 3 of anc + item 3 of ofs - aleft into w
			    put ah * item 4 of anc + item 4 of ofs - atop into h
			    -- (bigger than its anchors give, as its text needs: grown towards its end, its beginning (0) or both ways (2), as
			    -- grow_horizontal and grow_vertical say)
			    put gdObjects[n]["@grow"] into gw
			    if item 1 of mn > w then
			      if item 1 of gw is 0 then subtract item 1 of mn - w from aleft
			      else if item 1 of gw is 2 then subtract (item 1 of mn - w) / 2 from aleft
			      put item 1 of mn into w
			    end if
			    if item 2 of mn > h then
			      if item 2 of gw is 0 then subtract item 2 of mn - h from atop
			      else if item 2 of gw is 2 then subtract (item 2 of mn - h) / 2 from atop
			      put item 2 of mn into h
			    end if
			    put aleft & "," & atop into pos
			    put pos into gdObjects[n]["position"]
			    put w & "," & h into gdObjects[n]["size"]
			  end if
			  put gdObjects[n]["@preset"] into pr
			  if pr is not empty then
			    -- (the anchors: wide presets take the parent's size, the others its place, kept as the node's place from then on)
			    if pr is 15 or pr is 10 or pr is 12 or pr is 13 then put pw into w
			    if pr is 15 or pr is 9 or pr is 11 or pr is 14 then put ph into h
			    put w & "," & h into gdObjects[n]["size"]
			    if pr is not 15 and pr is not 0 and pr is not 9 and pr is not 10 and gdObjects[n]["@presetAt"] is empty then
			      put 0 into ax
			      put 0 into ay
			      if pr is 1 or pr is 3 or pr is 6 or pr is 11 then put pw - w into ax
			      if pr is 5 or pr is 7 or pr is 8 or pr is 14 then put (pw - w) / 2 into ax
			      if pr is 2 or pr is 3 or pr is 7 or pr is 12 then put ph - h into ay
			      if pr is 4 or pr is 6 or pr is 8 or pr is 13 then put (ph - h) / 2 into ay
			      put ax & "," & ay into pos
			      put pos into gdObjects[n]["position"]
			      put true into gdObjects[n]["@presetAt"]
			    end if
			  end if
			  put item 1 of gdObjects[n]["scale"] into sc
			  -- (a scale worked out from a size not made here, as a SubViewport's, can be INF or NAN: drawn at 1)
			  if sc is not a number then put 1 into sc
			  put gdObjects[n]["pivot_offset"] into po
			  put px + ps * (item 1 of pos + item 1 of po * (1 - sc)) into x
			  put py + ps * (item 2 of pos + item 2 of po * (1 - sc)) into y
			  put ps * sc into gs
			  put x & "," & y & "," & (w * gs) & "," & (h * gs) into gdObjects[n]["@g"]
			  put (pv is not false) and (gdObjects[n]["visible"] is not false) into v
			  put v into gdObjects[n]["@gv"]
			  -- (inside a ScrollContainer or a control that clips: not drawn nor clicked unless wholly inside what it shows; the
			  -- children of one that draws, no more than it; a container that draws nothing, as the list a ScrollContainer scrolls,
			  -- leaves each child to itself)
			  put gdObjects[n]["@parent"] into p
			  put empty into clip
			  if char 1 of p is "@" then put gdObjects[p]["@gclipk"] into clip
			  put clip is not empty and not gdUiInside(gdObjects[n]["@g"], clip) into cut
			  put cut into gdObjects[n]["@gcut"]
			  put gdObjects[n]["@class"] into cn
			  if cut and not (cn is "Control" or cn ends with "BoxContainer" or cn is "GridContainer" or cn ends with "FlowContainer" or cn is "MarginContainer" or cn is "CenterContainer") then
			    put "0,0,0,0" into clip
			  else if gdObjects[n]["@class"] is "ScrollContainer" or gdObjects[n]["clip_contents"] is true then
			    put gdUiMeet(clip, gdObjects[n]["@g"]) into clip
			  end if
			  put clip into gdObjects[n]["@gclipk"]
			  put item 4 of gdObjects[n]["modulate"] into a
			  if a is empty then put 1 into a
			  put pa * a into a
			  put a into gdObjects[n]["@ga"]
			  put gs into gdObjects[n]["@gs"]
			  put pz + gdObjects[n]["z_index"] into z
			  if gdObjects[n]["@gz"] is not z then
			    if gdObjects[n]["@gz"] is not empty then put true into gdUiRestack
			    put z into gdObjects[n]["@gz"]
			  end if
			  put true into gdUiLook[n]
			  if gdObjects[n]["@class"] contains "Container" then gdUiArrange n, w, h
			  repeat for each line k in gdObjects[n]["@kids"]
			    gdUiLay k, x, y, w, h, v, a, gs, z
			  end repeat
			end gdUiLay""");
		h("""
			-- Whether rectangle r (x,y,w,h) lies wholly in c
			function gdUiInside r, c
			  if item 1 of r < item 1 of c - 1 or item 2 of r < item 2 of c - 1 then return false
			  return item 1 of r + item 3 of r <= item 1 of c + item 3 of c + 1 and item 2 of r + item 4 of r <= item 2 of c + item 4 of c + 1
			end gdUiInside""");
		h("""
			-- The rectangle two meet in (c empty: r)
			function gdUiMeet c, r
			  if c is empty then return r
			  put max(item 1 of c, item 1 of r) into x
			  put max(item 2 of c, item 2 of r) into y
			  put min(item 1 of c + item 3 of c, item 1 of r + item 3 of r) into x2
			  put min(item 2 of c + item 4 of c, item 2 of r + item 4 of r) into y2
			  return x & "," & y & "," & max(0, x2 - x) & "," & max(0, y2 - y)
			end gdUiMeet""");
		h("""
			-- A focused control in a ScrollContainer that follows focus: scrolled into its view (Godot's follow_focus)
			on gdUiFollow n
			  global gdObjects
			  put gdObjects[n]["@g"] into g
			  if g is empty then exit gdUiFollow
			  put gdObjects[n]["@parent"] into sc
			  repeat 32 times
			    if char 1 of sc is not "@" then exit repeat
			    if gdObjects[sc]["@class"] is "ScrollContainer" and gdObjects[sc]["follow_focus"] is true then
			      put gdObjects[sc]["@g"] into r
			      put item 2 of g - item 2 of r into top
			      put top + item 4 of g into bottom
			      put 0 + gdObjects[sc]["scroll_vertical"] into sv
			      put sv into was
			      if top < 0 then add top to sv
			      else if bottom > item 4 of r then add bottom - item 4 of r to sv
			      put max(0, round(sv)) into sv
			      if sv is not was then
			        put sv into gdObjects[sc]["scroll_vertical"]
			        gdNTouch sc
			      end if
			      exit repeat
			    end if
			    put gdObjects[sc]["@parent"] into sc
			  end repeat
			end gdUiFollow""");
		h("""
			-- A node's least size, as Godot's: its custom_minimum_size, at least what its text needs (a label, a button) or its
			-- children (a container); another node's size stands for what it needs (§7.3)
			function gdUiMin n
			  global gdObjects, gdUiMinOf
			  put gdUiMinOf[n] into r
			  if r is not empty then return r
			  put gdObjects[n]["custom_minimum_size"] into m
			  put gdUiNeed(n, gdObjects[n]["@class"]) into z
			  if z is empty then put gdObjects[n]["size"] into z
			  put max(0, item 1 of m, item 1 of z) & "," & max(0, item 2 of m, item 2 of z) into r
			  put r into gdUiMinOf[n]
			  return r
			end gdUiMin""");
		h("""
			-- What a label's or a button's text needs, a container's children (Godot's own theme: a button's text 8 pixels in
			-- from each side), empty for the others
			function gdUiNeed n, c
			  global gdObjects
			  if c is "Label" or c is "RichTextLabel" or c is "Button" or c is "LinkButton" or c is "MenuButton" or c is "CheckBox" or c is "CheckButton" then
			    put gdObjects[n]["text"] into t
			    if c is "RichTextLabel" then put gdUiPlain(t) into t
			    put gdUiTheme(n, "font_sizes", "font_size", c) into fs
			    if fs is not a number or fs < 1 then put 16 into fs
			    put gdUiTheme(n, "fonts", "font", c) into f
			    put 0 into longest
			    put 0 into cnt
			    repeat for each line l in t
			      add 1 to cnt
			      if l is not empty then put max(longest, item 1 of gdStringSize(f, l, fs)) into longest
			    end repeat
			    if t is not empty and char length(t) of t is return then add 1 to cnt
			    if c is "Label" or c is "RichTextLabel" then
			      put max(1, cnt) * round(fs * 1.4 + 0.49) into hh
			      -- (a label that wraps: as narrow as it is made, as many lines as its width takes)
			      if gdObjects[n]["autowrap_mode"] is a number and gdObjects[n]["autowrap_mode"] > 0 then
			        put item 1 of gdObjects[n]["size"] into ww
			        if ww > 0 and longest > ww then put (trunc(longest / ww) + 1) * round(fs * 1.4 + 0.49) into hh
			        return "0," & hh
			      end if
			      return longest & "," & hh
			    end if
			    if gdObjects[n]["icon"] is not empty then add fs + 4 to longest
			    if c is "CheckBox" or c is "CheckButton" then return longest + 32 & "," & fs + 15
			    return longest + 16 & "," & fs + 15
			  end if
			  if c is "TextureRect" then
			    if gdObjects[n]["expand_mode"] is not empty and gdObjects[n]["expand_mode"] is not 0 then return "0,0"
			    if gdObjects[n]["texture"] is empty then return "0,0"
			    return gdTexSize(gdObjects[n]["texture"])
			  end if
			  if not (c contains "Container") then return empty
			  put 0 into mw
			  put 0 into mh
			  put 0 into cnt
			  if c is "HBoxContainer" or c is "VBoxContainer" or c is "BoxContainer" then
			    put c is "VBoxContainer" or gdObjects[n]["vertical"] is true into vert
			    repeat for each line k in gdObjects[n]["@kids"]
			      if gdObjects[k]["visible"] is false or gdObjects[k]["top_level"] is true or not gdUiIsControl(k) then next repeat
			      put gdUiMin(k) into m
			      add 1 to cnt
			      if vert then
			        put max(mw, item 1 of m) into mw
			        add item 2 of m to mh
			      else
			        add item 1 of m to mw
			        put max(mh, item 2 of m) into mh
			      end if
			    end repeat
			    if cnt > 1 then
			      put gdUiTheme(n, "constants", "separation", c) * (cnt - 1) into sp
			      if vert then add sp to mh
			      else add sp to mw
			    end if
			    return mw & "," & mh
			  end if
			  if c is "GridContainer" then
			    put max(1, gdObjects[n]["columns"]) into cols
			    put 0 into i
			    repeat for each line k in gdObjects[n]["@kids"]
			      if gdObjects[k]["visible"] is false or not gdUiIsControl(k) then next repeat
			      put gdUiMin(k) into m
			      put max(cw[i mod cols], item 1 of m) into cw[i mod cols]
			      put max(rh[i div cols], item 2 of m) into rh[i div cols]
			      add 1 to i
			    end repeat
			    if i = 0 then return "0,0"
			    put min(i, cols) into nc
			    put (i + cols - 1) div cols into nr
			    repeat with j = 0 to nc - 1
			      add cw[j] to mw
			    end repeat
			    repeat with j = 0 to nr - 1
			      add rh[j] to mh
			    end repeat
			    return mw + (nc - 1) * gdUiTheme(n, "constants", "h_separation", c) & "," & mh + (nr - 1) * gdUiTheme(n, "constants", "v_separation", c)
			  end if
			  if c is "ScrollContainer" then return "0,0"
			  repeat for each line k in gdObjects[n]["@kids"]
			    if gdObjects[k]["visible"] is false or not gdUiIsControl(k) then next repeat
			    put gdUiMin(k) into m
			    put max(mw, item 1 of m) into mw
			    put max(mh, item 2 of m) into mh
			  end repeat
			  put gdUiInsets(n, c) into ins
			  return mw + item 1 of ins + item 3 of ins & "," & mh + item 2 of ins + item 4 of ins
			end gdUiNeed""");
		h("""
			-- Whether a node is a Control (a container places it)
			function gdUiIsControl k
			  global gdObjects
			  put gdObjects[k]["@class"] into c
			  if c is empty or c contains "2D" or c is "Node" or c is "Timer" or c is "AnimationPlayer" or c is "CanvasLayer" or c contains "Audio" or c contains "3D" then return false
			  return true
			end gdUiIsControl""");
		h("""
			-- A MarginContainer's margins, a PanelContainer's style's content margins: left, top, right, bottom
			function gdUiInsets n, c
			  global gdObjects
			  if c is "MarginContainer" then
			    return gdUiTheme(n, "constants", "margin_left", c) + 0 & "," & gdUiTheme(n, "constants", "margin_top", c) + 0 & "," & gdUiTheme(n, "constants", "margin_right", c) + 0 & "," & gdUiTheme(n, "constants", "margin_bottom", c) + 0
			  end if
			  if c is "PanelContainer" then
			    put gdUiTheme(n, "styles", "panel", c) into st
			    if st is an array then return max(0, st["content_margin_left"]) & "," & max(0, st["content_margin_top"]) & "," & max(0, st["content_margin_right"]) & "," & max(0, st["content_margin_bottom"])
			  end if
			  return "0,0,0,0"
			end gdUiInsets""");
		h("""
			-- A container places its children (they are placed again after it)
			on gdUiArrange n, w, h
			  global gdObjects
			  put gdObjects[n]["@class"] into c
			  put gdObjects[n]["@kids"] into ks
			  if c is "HBoxContainer" or c is "VBoxContainer" or c is "BoxContainer" then
			    -- (Godot's: each child as long as it needs, the room left to the ones that expand (by stretch_ratio), else placed by
			    -- alignment; across, filled or shrunk to the start, centre or end by its size flags)
			    put gdUiTheme(n, "constants", "separation", c) into sep
			    put c is "VBoxContainer" or gdObjects[n]["vertical"] is true into vert
			    if vert then put "size_flags_vertical" into fa
			    else put "size_flags_horizontal" into fa
			    if vert then put "size_flags_horizontal" into fx
			    else put "size_flags_vertical" into fx
			    put empty into vis
			    put 0 into total
			    put 0 into ratios
			    repeat for each line k in ks
			      if gdObjects[k]["visible"] is false or gdObjects[k]["top_level"] is true or not gdUiIsControl(k) then next repeat
			      put k & return after vis
			      put gdUiMin(k) into m
			      if vert then add item 2 of m to total
			      else add item 1 of m to total
			      put gdObjects[k][fa] into fl
			      if fl is not a number then put 1 into fl
			      if gdBits(fl, 2, 1) is not 0 then
			        put gdObjects[k]["size_flags_stretch_ratio"] into sr
			        if sr is not a number then put 1 into sr
			        add sr to ratios
			      end if
			    end repeat
			    put the number of lines of vis into cnt
			    if cnt > 1 then add sep * (cnt - 1) to total
			    if vert then put h - total into room
			    else put w - total into room
			    put 0 into at
			    if ratios is 0 and room > 0 then
			      if gdObjects[n]["alignment"] is 1 then put room / 2 into at
			      else if gdObjects[n]["alignment"] is 2 then put room into at
			    end if
			    if vert then put w into full
			    else put h into full
			    repeat for each line k in vis
			      put gdUiMin(k) into m
			      if vert then put item 2 of m into along
			      else put item 1 of m into along
			      put gdObjects[k][fa] into fl
			      if fl is not a number then put 1 into fl
			      if ratios > 0 and room > 0 and gdBits(fl, 2, 1) is not 0 then
			        put gdObjects[k]["size_flags_stretch_ratio"] into sr
			        if sr is not a number then put 1 into sr
			        add room * sr / ratios to along
			      end if
			      put gdObjects[k][fx] into fl
			      if fl is not a number then put 1 into fl
			      if vert then put item 1 of m into mine
			      else put item 2 of m into mine
			      if gdBits(fl, 1, 1) is not 0 then
			        put max(full, mine) into across
			        put 0 into from
			      else
			        put mine into across
			        if gdBits(fl, 4, 1) is not 0 then put (full - mine) / 2 into from
			        else if gdBits(fl, 8, 1) is not 0 then put full - mine into from
			        else put 0 into from
			      end if
			      if vert then
			        put from & "," & at into gdObjects[k]["position"]
			        put across & "," & along into gdObjects[k]["size"]
			      else
			        put at & "," & from into gdObjects[k]["position"]
			        put along & "," & across into gdObjects[k]["size"]
			      end if
			      add along + sep to at
			    end repeat
			  else if c is "GridContainer" then
			    put max(1, gdObjects[n]["columns"]) into cols
			    put gdUiTheme(n, "constants", "h_separation", c) into hs
			    put gdUiTheme(n, "constants", "v_separation", c) into vs
			    put empty into cw
			    put empty into rh
			    repeat with j = 0 to max(the number of lines of ks, cols)
			      put 0 into cw[j]
			      put 0 into rh[j]
			    end repeat
			    put 0 into i
			    repeat for each line k in ks
			      if gdObjects[k]["visible"] is false then next repeat
			      put gdUiMin(k) into m
			      put i mod cols into cx
			      put i div cols into cy
			      put max(cw[cx], item 1 of m) into cw[cx]
			      put max(rh[cy], item 2 of m) into rh[cy]
			      add 1 to i
			    end repeat
			    put 0 into i
			    put 0 into y
			    repeat for each line k in ks
			      if gdObjects[k]["visible"] is false then next repeat
			      put i mod cols into cx
			      put i div cols into cy
			      if cx is 0 and i > 0 then add rh[cy - 1] + vs to y
			      put 0 into x
			      repeat with j = 0 to cx - 1
			        add cw[j] + hs to x
			      end repeat
			      put x & "," & y into gdObjects[k]["position"]
			      put cw[cx] & "," & rh[cy] into gdObjects[k]["size"]
			      add 1 to i
			    end repeat
			  else if c is "CenterContainer" then
			    repeat for each line k in ks
			      put gdUiMin(k) into m
			      put (w - item 1 of m) / 2 & "," & (h - item 2 of m) / 2 into gdObjects[k]["position"]
			      put m into gdObjects[k]["size"]
			    end repeat
			  else if c is "ScrollContainer" then
			    repeat for each line k in ks
			      put gdUiMin(k) into m
			      put -(0 + gdObjects[n]["scroll_horizontal"]) & "," & -(0 + gdObjects[n]["scroll_vertical"]) into gdObjects[k]["position"]
			      put item 1 of m into mw
			      put item 2 of m into mh
			      if gdObjects[n]["horizontal_scroll_mode"] is 0 then put max(mw, w) into mw
			      if gdObjects[n]["vertical_scroll_mode"] is 0 then put max(mh, h) into mh
			      put mw & "," & mh into gdObjects[k]["size"]
			    end repeat
			  else
			    -- MarginContainer, PanelContainer and the others: the children inside the margins
			    put gdUiInsets(n, c) into ins
			    put item 1 of ins into ml
			    put item 2 of ins into mt
			    put item 3 of ins into mr
			    put item 4 of ins into mb
			    repeat for each line k in ks
			      if not gdUiIsControl(k) then next repeat
			      put ml & "," & mt into gdObjects[k]["position"]
			      put max(0, w - ml - mr) & "," & max(0, h - mt - mb) into gdObjects[k]["size"]
			    end repeat
			  end if
			end gdUiArrange""");
		h("""
			-- The nodes in the order they are drawn: the tree's order, by z_index
			function gdUiPaintOrder
			  global gdUiRoots, gdObjects, gdUiAcc, gdUiSeq, gdUiZ
			  put empty into gdUiAcc
			  put 0 into gdUiSeq
			  put false into gdUiZ
			  repeat for each line r in gdUiRoots
			    -- (the scene's root itself: what its _draw draws, over the children below 0 and under the others)
			    add 1 to gdUiSeq
			    put gdUiSeq & "," & r & return after gdUiAcc
			    repeat for each line k in gdObjects[r]["@kids"]
			      gdUiCollect k, 0
			    end repeat
			  end repeat
			  if gdUiZ then sort lines of gdUiAcc numeric by item 1 of each
			  put empty into r
			  repeat for each line l in gdUiAcc
			    put item 2 of l & return after r
			  end repeat
			  return r
			end gdUiPaintOrder""");
		h("""
			-- (a CanvasLayer's nodes drawn by its layer: below 0 under the others, over them above; the camera moves layer 0)
			-- (a child with show_behind_parent: before its parent, under what the parent draws)
			on gdUiCollect n, ly
			  global gdObjects, gdUiAcc, gdUiSeq, gdUiZ
			  if gdObjects[n]["@class"] is "CanvasLayer" then put gdObjects[n]["layer"] + 0 into ly
			  if gdObjects[n]["@layer"] is not ly then put ly into gdObjects[n]["@layer"]
			  put gdObjects[n]["@gz"] into z
			  if z is empty then put 0 into z
			  if z is not 0 or ly is not 0 then put true into gdUiZ
			  repeat for each line k in gdObjects[n]["@kids"]
			    if gdObjects[k]["show_behind_parent"] is true then gdUiCollect k, ly
			  end repeat
			  add 1 to gdUiSeq
			  put (ly * 10000000000 + z * 1000000 + gdUiSeq) & "," & n & return after gdUiAcc
			  repeat for each line k in gdObjects[n]["@kids"]
			    if gdObjects[k]["show_behind_parent"] is not true then gdUiCollect k, ly
			  end repeat
			end gdUiCollect""");
		h("""
			-- The parts a node is drawn with
			function gdUiKinds n
			  global gdObjects
			  put gdObjects[n]["@class"] into c
			  if c is "Label" or c is "RichTextLabel" then return "field"
			  if c is "Panel" or c is "PanelContainer" or c is "ColorRect" or c is "TextureRect" or c is "NinePatchRect" or c is "Line2D" or c is "Polygon2D" then return "shape"
			  if c is "TextureButton" then return "shape"
			  if c is "AnimatedSprite2D" or c is "CPUParticles2D" or c is "TileMapLayer" then return "sprite"
			  if c is "Sprite2D" then
			    if gdSprPlain(n) then return "shape"
			    return "sprite"
			  end if
			  if c contains "Button" or c is "CheckBox" then
			    if gdObjects[n]["icon"] is not empty then return "shape,shape2,icon,field"
			    return "shape,shape2,field"
			  end if
			  if c is "ProgressBar" then
			    if gdObjects[n]["show_percentage"] is true then return "shape,shape2,field"
			    return "shape,shape2"
			  end if
			  if c is "LineEdit" or c is "TextEdit" then return "shape,shape2,field"
			  return empty
			end gdUiKinds""");
		h("""
			on gdUiDropOwn n
			  global gdObjects
			  repeat for each item w in "@shape,@shape2,@icon"
			    put gdObjects[n][w] into s
			    if s is not empty then
			      delete card shape id s
			      put empty into gdObjects[n][w]
			      put empty into gdObjects[n][w & "Key"]
			      put empty into gdObjects[n][w & "Tex"]
			    end if
			  end repeat
			  put gdObjects[n]["@field"] into s
			  if s is not empty then
			    delete card field id s
			    put empty into gdObjects[n]["@field"]
			    put empty into gdObjects[n]["@fieldLook"]
			    put empty into gdObjects[n]["@fieldText"]
			    put empty into gdObjects[n]["@fieldRect"]
			  end if
			  put empty into gdObjects[n]["@made"]
			end gdUiDropOwn""");
		h("""
			-- The parts of all the nodes drawn deleted (the card's scene made again where it is: reload_current_scene, §9.6.1)
			on gdUiDropAll
			  global gdObjects, gdUiOrder
			  repeat for each line k in gdUiOrder
			    if gdObjects[k]["@class"] is empty then next repeat
			    if gdObjects[k]["@made"] is not empty then gdUiDropOwn k
			    gdDrawDrop k
			    gdUiDropSprite k
			  end repeat
			end gdUiDropAll""");
		h("""
			on gdUiDropParts n
			  global gdObjects
			  repeat for each line k in gdObjects[n]["@kids"]
			    gdUiDropParts k
			  end repeat
			  if gdObjects[n]["@made"] is not empty then gdUiDropOwn n
			  if gdObjects[n]["@3id"] is not empty then gd3Drop n
			  gdDrawDrop n
			  gdUiDropSprite n
			end gdUiDropParts""");
		h("""
			-- The parts the nodes had on the card left (they went with it, spawned): forgotten, made again on the card shown
			on gdUiForgetParts
			  global gdObjects, gdUiOrder
			  repeat for each line k in gdUiOrder
			    if gdObjects[k]["@class"] is empty then next repeat
			    repeat for each item w in "@shape,@shape2,@icon,@field"
			      put empty into gdObjects[k][w]
			      put empty into gdObjects[k][w & "Key"]
			      put empty into gdObjects[k][w & "Tex"]
			    end repeat
			    repeat for each item w in "@fieldLook,@fieldText,@fieldRect,@made,@sprite,@spriteLook,@depth,@emitter,@emLook,@emOn,@tl,@tlLook"
			      put empty into gdObjects[k][w]
			    end repeat
			  end repeat
			  put empty into gdUiOrder
			end gdUiForgetParts""");
		h("""
			-- The card shown again: the nodes' parts went with the card left, they are made again
			on gdUiShown
			  global gdUiRestack, gdCamWas
			  gdUiForgetParts
			  put true into gdUiRestack
			  -- (the camera's view set again on the card)
			  put "-" into gdCamWas
			  gdUiTouchAll
			  gd3Shown
			  gdUiSync
			end gdUiShown""");
		h("""
			-- Each step: the pointer over the buttons, Return on the button with the focus, an arrow key moving the focus to the
			-- nearest control that way (Godot's ui_up, ui_down…), the changes drawn
			on gdUiFrame
			  global gdUiAccept, gdUiWasReturn, gdUiFocus, gdObjects, gdUiWasNav
			  gdUiHover
			  if gdUiAccept is not false then
			    put keyPressed("return") into k
			    if k and gdUiWasReturn is not true and gdUiFocus is not empty then
			      if gdObjects[gdUiFocus]["disabled"] is not true and gdObjects[gdUiFocus]["@gv"] is true then gdNEmit gdUiFocus, "pressed"
			    end if
			    put k into gdUiWasReturn
			  end if
			  if gdUiFocus is not empty then
			    put empty into nav
			    repeat for each item d in "up,down,left,right"
			      if keyPressed(d) then put d into nav
			    end repeat
			    if nav is not gdUiWasNav then
			      put nav into gdUiWasNav
			      if nav is not empty and gdObjects[gdUiFocus]["@gv"] is true then gdUiFocusMove nav
			    end if
			  end if
			  gdUiSync
			end gdUiFrame""");
		h("""
			-- The focus moved by an arrow key: to the nearest control that takes it wholly beyond the one with it that way
			on gdUiFocusMove d
			  global gdObjects, gdUiOrder, gdUiFocus
			  put gdObjects[gdUiFocus]["@g"] into g
			  put item 1 of g into x0
			  put item 2 of g into y0
			  put x0 + item 3 of g into x1
			  put y0 + item 4 of g into y1
			  put empty into best
			  put 1e12 into bd
			  repeat for each line k in gdUiOrder
			    if k is gdUiFocus or k is empty then next repeat
			    put gdObjects[k]["@class"] into c
			    if not (c contains "Button" or c is "CheckBox" or c is "LineEdit" or c is "TextEdit" or c contains "Slider" or c is "SpinBox" or c is "ItemList") then next repeat
			    if gdObjects[k]["@gv"] is not true or gdObjects[k]["focus_mode"] is 0 then next repeat
			    put gdObjects[k]["@g"] into h
			    put item 1 of h into a0
			    put item 2 of h into b0
			    put a0 + item 3 of h into a1
			    put b0 + item 4 of h into b1
			    if d is "down" and b0 < y1 - 0.5 then next repeat
			    if d is "up" and b1 > y0 + 0.5 then next repeat
			    if d is "right" and a0 < x1 - 0.5 then next repeat
			    if d is "left" and a1 > x0 + 0.5 then next repeat
			    put max(0, a0 - x1, x0 - a1) into gx
			    put max(0, b0 - y1, y0 - b1) into gy
			    put gx * gx + gy * gy into dist
			    if dist < bd then
			      put dist into bd
			      put k into best
			    end if
			  end repeat
			  if best is not empty then gdNFocus best
			end gdUiFocusMove""");
		// ---- what a node is drawn with
		h("""
			on gdUiParts n
			  global gdObjects, gdUiHot, gdUiDown, gdCamOn, gdCamL, gdCamT, gdCamZ
			  put gdObjects[n]["@class"] into c
			  put gdUiKinds(n) into kinds
			  if kinds is empty then exit gdUiParts
			  put gdObjects[n]["@g"] into g
			  put item 1 of g into x
			  put item 2 of g into y
			  put item 3 of g into w
			  put item 4 of g into h
			  put gdObjects[n]["@gv"] is true and gdObjects[n]["@gcut"] is not true into v
			  put item 4 of gdObjects[n]["self_modulate"] into a
			  if a is empty then put 1 into a
			  put a * gdObjects[n]["@ga"] into a
			  put gdObjects[n]["@gs"] into s
			  if s is empty then put 1 into s
			  -- (in the camera's layer: where the camera shows it)
			  if gdCamOn is true and gdObjects[n]["@layer"] + 0 is 0 then
			    put (x - gdCamL) * gdCamZ into x
			    put (y - gdCamT) * gdCamZ into y
			    put w * gdCamZ into w
			    put h * gdCamZ into h
			    put s * gdCamZ into s
			  end if
			  if c is "Label" or c is "RichTextLabel" then
			    put gdObjects[n]["text"] into t
			    if c is "RichTextLabel" then put gdUiPlain(t) into t
			    gdUiText n, x, y, w, h, t, gdUiTheme(n, "fonts", "font", c), s * gdUiTheme(n, "font_sizes", "font_size", c), gdUiTheme(n, "colors", "font_color", c), gdObjects[n]["horizontal_alignment"], gdObjects[n]["vertical_alignment"], gdObjects[n]["autowrap_mode"], v, a, true
			  else if c is "Panel" or c is "PanelContainer" then
			    gdUiBox n, "@shape", x, y, w, h, gdUiTheme(n, "styles", "panel", c), a, v
			  else if c is "ColorRect" then
			    -- (with a shader: the picture the shader draws is not made, and the rectangle under it is not drawn: §9.3)
			    if gdObjects[n]["material"] is not empty then
			      if gdObjects[gdObjects[n]["material"]]["@class"] is "ShaderMaterial" then put false into v
			    end if
			    put gdStyleNew() into st
			    put gdObjects[n]["color"] into st["bg_color"]
			    gdUiBox n, "@shape", x, y, w, h, st, a, v
			  else if c is "TextureRect" or c is "NinePatchRect" or c is "TextureButton" then
			    put gdObjects[n]["texture"] into tx
			    if c is "TextureButton" then put gdObjects[n]["texture_normal"] into tx
			    gdUiTex n, "@shape", x, y, w, h, tx, gdObjects[n]["stretch_mode"], a, v
			  else if c is "Line2D" then
			    gdUiLine n, x, y, s, a, v
			  else if c is "Polygon2D" then
			    gdUiPoly n, v, a
			  else if c is "Sprite2D" or c is "AnimatedSprite2D" then
			    if kinds is "shape" then gdUiSprShape n, v, a
			    else gdUiSprite n, v, a
			  else if c is "CPUParticles2D" then
			    gdUiEmitter n, v, a
			  else if c is "TileMapLayer" then
			    gdUiTiles n, v, a
			  else if c is "ProgressBar" then
			    put gdObjects[n]["max_value"] - gdObjects[n]["min_value"] into span
			    if span <= 0 then put 0 into r
			    else put max(0, min(1, (gdObjects[n]["value"] - gdObjects[n]["min_value"]) / span)) into r
			    gdUiBox n, "@shape", x, y, w, h, gdUiTheme(n, "styles", "background", c), a, v
			    gdUiBox n, "@shape2", x, y, w * r, h, gdUiTheme(n, "styles", "fill", c), a, v and r > 0
			    if kinds contains "field" then
			      gdUiText n, x, y, w, h, round(r * 100) & "%", gdUiTheme(n, "fonts", "font", c), s * gdUiTheme(n, "font_sizes", "font_size", c), gdUiTheme(n, "colors", "font_color", c), 1, 1, 0, v, a, true
			    end if
			  else if c is "LineEdit" or c is "TextEdit" then
			    put gdUiTheme(n, "styles", "normal", c) into st
			    gdUiBox n, "@shape", x, y, w, h, st, a, v
			    gdUiBox n, "@shape2", x, y, w, h, gdUiFocusStyle(n, c), a, v
			    put gdUiInner(st, x, y, w, h, s) into r
			    if gdObjects[n]["@textSet"] is true then
			      put empty into gdObjects[n]["@fieldText"]
			      put false into gdObjects[n]["@textSet"]
			    end if
			    gdUiText n, item 1 of r, item 2 of r, item 3 of r, item 4 of r, gdObjects[n]["text"], gdUiTheme(n, "fonts", "font", c), s * gdUiTheme(n, "font_sizes", "font_size", c), gdUiTheme(n, "colors", "font_color", c), gdObjects[n]["alignment"], 1, c is "TextEdit", v, a, gdObjects[n]["editable"] is false
			  else
			    -- a button: its look by what the pointer does, its icon on the left, its text
			    if gdObjects[n]["disabled"] is true then put "disabled" into state
			    else if gdUiDown is n and gdUiHot is n then put "pressed" into state
			    else if gdObjects[n]["button_pressed"] is true and gdObjects[n]["toggle_mode"] is true then put "pressed" into state
			    else if gdUiHot is n then put "hover" into state
			    else put "normal" into state
			    if gdObjects[n]["flat"] is true and state is not "pressed" then put empty into st
			    else put gdUiTheme(n, "styles", state, c) into st
			    gdUiBox n, "@shape", x, y, w, h, st, a, v
			    -- (the focused one: Godot's focus style over it)
			    gdUiBox n, "@shape2", x, y, w, h, gdUiFocusStyle(n, c), a, v
			    if state is "normal" then put "font_color" into fc else put "font_" & state & "_color" into fc
			    put gdUiInner(st, x, y, w, h, s) into r
			    if kinds contains "icon" then
			      put gdObjects[n]["icon"] into ic
			      put gdPictureSize(ic) into iz
			      put item 4 of r into ih
			      put gdUiTheme(n, "constants", "icon_max_width", c) * s into im
			      if gdObjects[n]["expand_icon"] is true and item 2 of iz > 0 then
			        put item 1 of iz * ih / item 2 of iz into iw
			      else
			        put item 1 of iz * s into iw
			        put min(ih, item 2 of iz * s) into ih
			      end if
			      if im > 0 and iw > im then
			        put ih * im / iw into ih
			        put im into iw
			      end if
			      gdUiTex n, "@icon", item 1 of r, item 2 of r + (item 4 of r - ih) / 2, iw, ih, ic, 5, a, v
			      put iw + s * gdUiTheme(n, "constants", "h_separation", c) into d
			      put item 1 of r + d into item 1 of r
			      put item 3 of r - d into item 3 of r
			    end if
			    gdUiText n, item 1 of r, item 2 of r, item 3 of r, item 4 of r, gdObjects[n]["text"], gdUiTheme(n, "fonts", "font", c), s * gdUiTheme(n, "font_sizes", "font_size", c), gdUiTheme(n, "colors", fc, c), gdObjects[n]["alignment"], 1, gdObjects[n]["autowrap_mode"], v, a, true
			    -- (a text wider than the button makes the button wider, Godot's least size)
			    put gdObjects[n]["@textW"] + w - item 3 of r into need
			    if v and need > w + 1 and gdObjects[n]["autowrap_mode"] is not among the items of "1,2,3" then
			      put round(need / s) & "," & item 2 of gdObjects[n]["size"] into gdObjects[n]["size"]
			      gdNTouch n
			    end if
			  end if
			  put kinds into gdObjects[n]["@made"]
			end gdUiParts""");
		h("""
			-- The focus style of the focused control (empty: none drawn)
			function gdUiFocusStyle n, c
			  global gdUiFocus, gdObjects
			  if gdUiFocus is not n or gdObjects[n]["focus_mode"] is 0 then return empty
			  return gdUiTheme(n, "styles", "focus", c)
			end gdUiFocusStyle""");
		h("""
			-- Inside a StyleBox's content margins: x,y,width,height
			function gdUiInner st, x, y, w, h, s
			  if st is not an array then return x & "," & y & "," & w & "," & h
			  put max(0, st["content_margin_left"]) * s into l
			  put max(0, st["content_margin_top"]) * s into t
			  put max(0, st["content_margin_right"]) * s into r
			  put max(0, st["content_margin_bottom"]) * s into b
			  return (x + l) & "," & (y + t) & "," & max(0, w - l - r) & "," & max(0, h - t - b)
			end gdUiInner""");
		h("""
			function gdUiPlain t
			  if t contains "[" then
			    put replaceText(t, "\\[/?(b|i|u|s|code|color|bgcolor|fgcolor|font|font_size|outline_size|outline_color|center|left|right|fill|indent|url|hint|wave|shake|rainbow|tornado|fade|pulse|p)(=[^\\]]*| [^\\]]*)?\\]", "") into t
			    replace "[lb]" with "[" in t
			    replace "[rb]" with "]" in t
			  end if
			  return t
			end gdUiPlain""");
		h("""
			-- A rectangle drawn as a StyleBoxFlat says (Godot draws the border inside it): a spawned shape
			on gdUiBox n, role, x, y, w, h, st, a, v
			  global gdObjects
			  put gdObjects[n][role] into s
			  -- (a StyleBoxTexture: its texture stretched over the box)
			  put st is an array and st["texture"] is not empty into textured
			  if s is not empty and gdObjects[n][role & "Kind"] is not textured then
			    put empty into gdObjects[n][role & "Key"]
			    if textured then
			      set the fill of card shape id s to none
			      set the stroke of card shape id s to none
			      set the roundRadius of card shape id s to 0
			      set the shadows of card shape id s to empty
			      set the stretchTexture of card shape id s to true
			    else
			      set the texture of card shape id s to empty
			      put empty into gdObjects[n][role & "Tex"]
			    end if
			  end if
			  if textured then
			    put true into gdObjects[n][role & "Kind"]
			    gdUiTex n, role, x, y, w, h, st["texture"], 0, a, v
			    exit gdUiBox
			  end if
			  put false into gdObjects[n][role & "Kind"]
			  if s is empty then
			    spawn shape
			    put word 4 of it into s
			    put s into gdObjects[n][role]
			    put empty into gdObjects[n][role & "Key"]
			  end if
			  put false into shown
			  if st is an array and st["@class"] is "StyleBoxFlat" and w >= 1 and h >= 1 and v then
			    put true into shown
			    put max(st["border_width_left"], st["border_width_top"], st["border_width_right"], st["border_width_bottom"]) into bw
			    put max(st["corner_radius_top_left"], st["corner_radius_top_right"], st["corner_radius_bottom_right"], st["corner_radius_bottom_left"]) into rr
			    if st["draw_center"] is false then put "none" into fill else put gdColor255(st["bg_color"]) into fill
			    if bw > 0 then put gdColor255(st["border_color"]) into stroke else put "none" into stroke
			    put empty into sh
			    if st["shadow_size"] > 0 then put item 1 of st["shadow_offset"] & "," & item 2 of st["shadow_offset"] & ",0," & st["shadow_size"] & "," & gdUiHex(st["shadow_color"]) into sh
			    put round(x + bw / 2) & "," & round(y + bw / 2) & "," & max(round(x + bw / 2) + 1, round(x + w - bw / 2)) & "," & max(round(y + bw / 2) + 1, round(y + h - bw / 2)) into r
			    put r & "|" & fill & "|" & stroke & "|" & bw & "|" & rr & "|" & sh & "|" & round((1 - a) * 100) into k
			  else
			    put "hidden" into k
			  end if
			  if gdObjects[n][role & "Key"] is k then exit gdUiBox
			  put gdObjects[n][role & "Key"] into was
			  put k into gdObjects[n][role & "Key"]
			  if not shown then
			    set the visible of card shape id s to false
			    exit gdUiBox
			  end if
			  set the rect of card shape id s to r
			  set the fill of card shape id s to fill
			  set the stroke of card shape id s to stroke
			  if bw > 0 then set the strokeWidth of card shape id s to bw
			  set the roundRadius of card shape id s to max(0, rr - bw / 2)
			  set the shadows of card shape id s to sh
			  set the blendLevel of card shape id s to round((1 - a) * 100)
			  if was is "hidden" or was is empty then set the visible of card shape id s to true
			end gdUiBox""");
		h("""
			-- A Godot colour as a shadow's "#AARRGGBB"
			function gdUiHex c
			  put gdColor255(c) into c
			  put "0123456789ABCDEF" into d
			  put "#" into r
			  repeat for each item k in "4,1,2,3"
			    put round(item k of c) into n
			    if n is not a number then put 255 into n
			    put max(0, min(255, n)) into n
			    put char (n div 16) + 1 of d & char (n mod 16) + 1 of d after r
			  end repeat
			  return r
			end gdUiHex""");
		h("""
			-- A picture in a rectangle (TextureRect's stretch_mode: 0 scale, 2 keep, 3 centred, 4-6 keep its shape): a shape with the texture
			on gdUiTex n, role, x, y, w, h, tx, mode, a, v
			  global gdObjects
			  put gdObjects[n][role] into s
			  if s is empty then
			    spawn shape
			    put word 4 of it into s
			    put s into gdObjects[n][role]
			    put empty into gdObjects[n][role & "Key"]
			    put empty into gdObjects[n][role & "Tex"]
			    set the fill of card shape id s to none
			    set the stroke of card shape id s to none
			    set the stretchTexture of card shape id s to true
			  end if
			  put false into shown
			  if tx is not empty and v and w >= 1 and h >= 1 then
			    put gdPictureSize(tx) into z
			    put item 1 of z into tw
			    put item 2 of z into th
			    if tw > 0 and th > 0 then
			      put true into shown
			      if mode is 2 or mode is 3 then
			        if mode is 3 then
			          add (w - tw) / 2 to x
			          add (h - th) / 2 to y
			        end if
			        put tw into w
			        put th into h
			      else if mode >= 4 then
			        put min(w / tw, h / th) into f
			        if mode is not 4 then
			          add (w - tw * f) / 2 to x
			          add (h - th * f) / 2 to y
			        end if
			        put tw * f into w
			        put th * f into h
			      end if
			      put round(x) & "," & round(y) & "," & max(round(x) + 1, round(x + w)) & "," & max(round(y) + 1, round(y + h)) into r
			    end if
			  end if
			  if shown then put r & "|" & round((1 - a) * 100) & "|" & tx into k else put "hidden" into k
			  if gdObjects[n][role & "Key"] is k then exit gdUiTex
			  put gdObjects[n][role & "Key"] into was
			  put k into gdObjects[n][role & "Key"]
			  if not shown then
			    set the visible of card shape id s to false
			    exit gdUiTex
			  end if
			  if gdObjects[n][role & "Tex"] is not tx then
			    set the texture of card shape id s to gdPictureData(tx)
			    put tx into gdObjects[n][role & "Tex"]
			  end if
			  set the rect of card shape id s to r
			  set the blendLevel of card shape id s to round((1 - a) * 100)
			  if was is "hidden" or was is empty then set the visible of card shape id s to true
			end gdUiTex""");
		h("""
			-- Line2D: a line through its points (closed: back to the first), placed, turned and scaled as the node is
			on gdUiLine n, x, y, s, a, v
			  global gdObjects
			  put gdObjects[n]["@shape"] into sp
			  if sp is empty then
			    spawn shape
			    put word 4 of it into sp
			    put sp into gdObjects[n]["@shape"]
			    put empty into gdObjects[n]["@shapeKey"]
			    set the kind of card shape id sp to "line"
			    set the fill of card shape id sp to none
			  end if
			  put gdObjects[n]["points"] into ps
			  put empty into pts
			  put empty into k
			  if v and ps is an array then
			    put gdNXfV(n) into m
			    put sqrt(abs(item 1 of m * item 4 of m - item 2 of m * item 3 of m)) into s
			    repeat with i = 0 to the number of elements of ps - 1
			      put item 1 of ps[i] into px
			      put item 2 of ps[i] into py
			      put round(item 1 of m * px + item 3 of m * py + item 5 of m) & "," & round(item 2 of m * px + item 4 of m * py + item 6 of m) & return after pts
			    end repeat
			    if gdObjects[n]["closed"] is true and the number of lines of pts > 2 then put line 1 of pts & return after pts
			  end if
			  put gdColor255(gdTinted(n, gdObjects[n]["default_color"])) into col
			  if v and the number of lines of pts >= 2 then
			    put pts & "|" & col & "|" & max(1, round(s * gdObjects[n]["width"])) & "|" & round((1 - a) * 100) into k
			  else put "hidden" into k
			  if gdObjects[n]["@shapeKey"] is k then exit gdUiLine
			  put gdObjects[n]["@shapeKey"] into was
			  put k into gdObjects[n]["@shapeKey"]
			  if k is "hidden" then
			    set the visible of card shape id sp to false
			    exit gdUiLine
			  end if
			  set the points of card shape id sp to pts
			  set the stroke of card shape id sp to col
			  set the strokeWidth of card shape id sp to max(1, round(s * gdObjects[n]["width"]))
			  set the blendLevel of card shape id sp to round((1 - a) * 100)
			  if was is "hidden" or was is empty then set the visible of card shape id sp to true
			end gdUiLine""");
		h("""
			-- Polygon2D: a polygon filled with its colour through its points (offset added), placed as the node is
			on gdUiPoly n, v, a
			  global gdObjects
			  put gdObjects[n]["@shape"] into sp
			  if sp is empty then
			    spawn shape
			    put word 4 of it into sp
			    put sp into gdObjects[n]["@shape"]
			    put empty into gdObjects[n]["@shapeKey"]
			    set the kind of card shape id sp to "polygon"
			    set the stroke of card shape id sp to none
			  end if
			  put gdObjects[n]["polygon"] into ps
			  put empty into pts
			  if v and ps is an array then
			    put gdNXfV(n) into m
			    put item 1 of gdObjects[n]["offset"] + 0 into ox
			    put item 2 of gdObjects[n]["offset"] + 0 into oy
			    repeat with i = 0 to the number of elements of ps - 1
			      put item 1 of ps[i] + ox into px
			      put item 2 of ps[i] + oy into py
			      put round(item 1 of m * px + item 3 of m * py + item 5 of m) & "," & round(item 2 of m * px + item 4 of m * py + item 6 of m) & return after pts
			    end repeat
			  end if
			  put gdColor255(gdTinted(n, gdObjects[n]["color"])) into col
			  if v and the number of lines of pts >= 3 then put pts & "|" & col & "|" & round((1 - a) * 100) into k
			  else put "hidden" into k
			  if gdObjects[n]["@shapeKey"] is k then exit gdUiPoly
			  put gdObjects[n]["@shapeKey"] into was
			  put k into gdObjects[n]["@shapeKey"]
			  if k is "hidden" then
			    set the visible of card shape id sp to false
			    exit gdUiPoly
			  end if
			  set the points of card shape id sp to pts
			  set the fill of card shape id sp to col
			  set the blendLevel of card shape id sp to round((1 - a) * 100)
			  if was is "hidden" or was is empty then set the visible of card shape id sp to true
			end gdUiPoly""");
		h("""
			-- A colour (0-1) multiplied by the node's self_modulate and its and its parents' modulate colours (their alpha apart)
			function gdTinted n, c
			  if c is empty then put "1,1,1,1" into c
			  if the number of items of c < 3 then put gdColorHex(c) into c
			  put gdSprTint(n) into t
			  return (item 1 of c * item 1 of t / 255) & "," & (item 2 of c * item 2 of t / 255) & "," & (item 3 of c * item 3 of t / 255) & "," & item 4 of c
			end gdTinted""");
		h("""
			-- Line2D's points: add_point (at: -1 the end), set_point_position, remove_point
			on gdNAddPoint n, p, at
			  global gdObjects
			  if n is empty or char 1 of n is not "@" then exit gdNAddPoint
			  put gdObjects[n]["points"] into ps
			  put 0 into c
			  if ps is an array then put the number of elements of ps into c
			  else put empty into ps
			  if at is empty or at < 0 or at > c then put c into at
			  repeat with i = c down to at + 1
			    put ps[i - 1] into ps[i]
			  end repeat
			  put p into ps[at]
			  put ps into gdObjects[n]["points"]
			  gdNTouch n
			end gdNAddPoint""");
		h("""
			-- An element of an array a function gave
			function gdArrAt a, i
			  return a[i]
			end gdArrAt""");
		h("""
			on gdNSetPoint n, i, p
			  global gdObjects
			  if n is empty or char 1 of n is not "@" then exit gdNSetPoint
			  put gdObjects[n]["points"] into ps
			  if ps is not an array then exit gdNSetPoint
			  put p into ps[i]
			  put ps into gdObjects[n]["points"]
			  gdNTouch n
			end gdNSetPoint""");
		h("""
			on gdNRemovePoint n, i
			  global gdObjects
			  if n is empty or char 1 of n is not "@" then exit gdNRemovePoint
			  put gdObjects[n]["points"] into ps
			  if ps is not an array then exit gdNRemovePoint
			  put the number of elements of ps into c
			  put empty into r
			  put 0 into j
			  repeat with k = 0 to c - 1
			    if k is i then next repeat
			    put ps[k] into r[j]
			    add 1 to j
			  end repeat
			  put r into gdObjects[n]["points"]
			  gdNTouch n
			end gdNRemovePoint""");
		h("""
			-- Sprite2D, AnimatedSprite2D: a spawned sprite in the card's sprite layer (GODOT-NODES-SPEC-ja.md §9.2), its picture the
			-- texture's stack icon (a part of it: an AtlasTexture's region, region_rect, a frame of hframes × vframes), placed, turned
			-- and scaled as the node is, tinted by the modulates; a: its opacity (0-1)
			on gdUiSprite n, v, a
			  global gdObjects
			  put gdObjects[n]["@sprite"] into s
			  put gdSprTex(n) into t
			  put gdTexPath(t) into p
			  put empty into ic
			  if p is not empty and v and a > 0 then put gdPictureIcon(p) into ic
			  if ic is not empty then
			    put "0,0," & gdPictureSize(p) into rg
			    if char 1 of t is "@" then
			      if item 3 of gdObjects[t]["region"] > 0 then put gdObjects[t]["region"] into rg
			    end if
			    if gdObjects[n]["@class"] is "Sprite2D" then
			      if gdObjects[n]["region_enabled"] is true and item 3 of gdObjects[n]["region_rect"] > 0 then put gdObjects[n]["region_rect"] into rg
			      put max(1, gdObjects[n]["hframes"]) into hf
			      put max(1, gdObjects[n]["vframes"]) into vf
			      if hf > 1 or vf > 1 then
			        put item 3 of rg / hf into fw
			        put item 4 of rg / vf into fh
			        put gdObjects[n]["frame"] mod (hf * vf) into fr
			        put (item 1 of rg + (fr mod hf) * fw) & "," & (item 2 of rg + (fr div hf) * fh) & "," & fw & "," & fh into rg
			      end if
			    end if
			    if item 3 of rg <= 0 or item 4 of rg <= 0 then put empty into ic
			  end if
			  if ic is empty then
			    if s is not empty and gdObjects[n]["@spriteLook"] is not "hidden" then
			      set the visible of sprite id s to false
			      put "hidden" into gdObjects[n]["@spriteLook"]
			    end if
			    exit gdUiSprite
			  end if
			  if s is empty then
			    spawn sprite from icon (item 1 of ic)
			    put word 3 of it into s
			    put s into gdObjects[n]["@sprite"]
			    put empty into gdObjects[n]["@spriteLook"]
			    put empty into gdObjects[n]["@spriteAt"]
			    put empty into gdObjects[n]["@spritePic"]
			    set the smooth of sprite id s to true
			    if gdObjects[n]["@depth"] is not empty then set the depth of sprite id s to gdObjects[n]["@depth"]
			  end if
			  -- (its picture: the icon's pixels, an SVG's twice the texture's; its background's colours taken out when its
			  -- material's shader does so, GODOT-NODES-SPEC-ja.md §11)
			  put item 2 of ic into k
			  put gdSprKey(n, p) into ky
			  put item 1 of ic & "|" & rg & "|" & ky into pk
			  if pk is not gdObjects[n]["@spritePic"] then
			    set the icon of sprite id s to item 1 of ic
			    set the region of sprite id s to (item 1 of rg * k) & "," & (item 2 of rg * k) & "," & ((item 1 of rg + item 3 of rg) * k) & "," & ((item 2 of rg + item 4 of rg) * k)
			    set the keyColor of sprite id s to line 1 of ky
			    set the keyTolerance of sprite id s to (line 2 of ky) + 0
			    set the keyFeather of sprite id s to (line 3 of ky) + 0
			    put pk into gdObjects[n]["@spritePic"]
			  end if
			  -- (its centre: centered and offset in the node's own place, then the node's transform)
			  put item 1 of gdObjects[n]["offset"] into cx
			  put item 2 of gdObjects[n]["offset"] into cy
			  if gdObjects[n]["centered"] is false then
			    add item 3 of rg / 2 to cx
			    add item 4 of rg / 2 to cy
			  end if
			  put gdNXf(n) into m
			  put (item 1 of m * cx + item 3 of m * cy + item 5 of m) & "," & (item 2 of m * cx + item 4 of m * cy + item 6 of m) into lc
			  if lc is not gdObjects[n]["@spriteAt"] then
			    set the loc of sprite id s to lc
			    put lc into gdObjects[n]["@spriteAt"]
			  end if
			  put sqrt(item 1 of m * item 1 of m + item 2 of m * item 2 of m) into sx
			  put sqrt(item 3 of m * item 3 of m + item 4 of m * item 4 of m) into sy
			  put gdObjects[n]["flip_h"] is true into fx
			  put gdObjects[n]["flip_v"] is true into fy
			  if item 1 of m * item 4 of m - item 2 of m * item 3 of m < 0 then put not fy into fy
			  put gdSprTint(n) into tn
			  put (item 3 of rg * sx) & "," & (item 4 of rg * sy) & "," & gdAtan2(item 2 of m, item 1 of m) & "," & fx & "," & fy & "," & tn & "," & a into lk
			  if lk is gdObjects[n]["@spriteLook"] then exit gdUiSprite
			  put gdObjects[n]["@spriteLook"] into was
			  put lk into gdObjects[n]["@spriteLook"]
			  set the width of sprite id s to item 1 of lk
			  set the height of sprite id s to item 2 of lk
			  set the rotation of sprite id s to item 3 of lk * 180 / pi
			  set the flipH of sprite id s to fx
			  set the flipV of sprite id s to fy
			  set the tint of sprite id s to tn
			  set the opacity of sprite id s to a * 100
			  if was is "hidden" then set the visible of sprite id s to true
			end gdUiSprite""");
		h("""
			-- A sprite's key colours (colours a line 1 with ; between them, tolerance, feather) when its material is a ShaderMaterial
			-- with a parameter named …key… turned on (a shader that takes a sprite sheet's background out): its picture's background
			-- colours the import found (gdPictureKey); empty: none (GODOT-NODES-SPEC-ja.md §11)
			function gdSprKey n, p
			  global gdObjects
			  put gdObjects[n]["material"] into m
			  if m is empty or m is an array then return empty
			  if gdObjects[m]["@class"] is not "ShaderMaterial" then return empty
			  put gdObjects[m] into ma
			  repeat for each key q in ma
			    if char 1 to 2 of q is "p:" and q contains "key" and ma[q] is true then return gdPictureKey(p)
			  end repeat
			  return empty
			end gdSprKey""");
		h("""
			-- A Sprite2D drawn as a part, among the other nodes' parts: its whole picture, not turned nor flipped, its tint near
			-- white (each colour 0.85 or more: the picture drawn as it is)
			function gdSprPlain n
			  global gdObjects, gdCameras
			  -- (with a camera: a sprite, that the card's spriteScroll moves)
			  if gdCameras is not empty then return false
			  put gdObjects[n]["texture"] into t
			  if t is empty or char 1 of t is "@" then return false
			  if gdObjects[n]["region_enabled"] is true or gdObjects[n]["hframes"] > 1 or gdObjects[n]["vframes"] > 1 then return false
			  if gdObjects[n]["rotation"] is not 0 or gdObjects[n]["flip_h"] is true or gdObjects[n]["flip_v"] is true then return false
			  -- (its material takes its background out: a sprite, whose keyColor does it, §11)
			  if gdSprKey(n, t) is not empty then return false
			  put gdSprTint(n) into c
			  return min(item 1 of c, item 2 of c, item 3 of c) >= 217
			end gdSprPlain""");
		h("""
			-- Such a Sprite2D: a shape with its picture, where the node's transform puts it (its turn apart)
			on gdUiSprShape n, v, a
			  global gdObjects
			  gdUiDropSprite n
			  put gdObjects[n]["texture"] into t
			  put gdPictureSize(t) into z
			  put item 1 of gdObjects[n]["offset"] + 0 into cx
			  put item 2 of gdObjects[n]["offset"] + 0 into cy
			  if gdObjects[n]["centered"] is false then
			    add item 1 of z / 2 to cx
			    add item 2 of z / 2 to cy
			  end if
			  put gdNXfV(n) into m
			  put item 1 of m * cx + item 3 of m * cy + item 5 of m into px
			  put item 2 of m * cx + item 4 of m * cy + item 6 of m into py
			  put item 1 of z * sqrt(item 1 of m * item 1 of m + item 2 of m * item 2 of m) into w
			  put item 2 of z * sqrt(item 3 of m * item 3 of m + item 4 of m * item 4 of m) into h
			  gdUiTex n, "@shape", px - w / 2, py - h / 2, w, h, t, 0, a, v
			end gdUiSprShape""");
		h("""
			-- The colour a sprite is multiplied by (0-255): its self_modulate, its and its parents' modulate
			function gdSprTint n
			  global gdObjects
			  put gdObjects[n]["self_modulate"] into c
			  put 1 into r
			  put 1 into g
			  put 1 into b
			  if item 3 of c is not empty then
			    put item 1 of c into r
			    put item 2 of c into g
			    put item 3 of c into b
			  end if
			  repeat 64 times
			    if n is empty or char 1 of n is not "@" or gdObjects[n]["@class"] is empty then exit repeat
			    put gdObjects[n]["modulate"] into c
			    if item 3 of c is not empty then
			      multiply r by item 1 of c
			      multiply g by item 2 of c
			      multiply b by item 3 of c
			    end if
			    put gdObjects[n]["@parent"] into n
			  end repeat
			  return max(0, min(255, round(r * 255))) & "," & max(0, min(255, round(g * 255))) & "," & max(0, min(255, round(b * 255)))
			end gdSprTint""");
		h("""
			-- What a Sprite2D or an AnimatedSprite2D shows: a texture (a picture's path or an AtlasTexture), else empty
			function gdSprTex n
			  global gdObjects
			  if gdObjects[n]["@class"] is not "AnimatedSprite2D" then return gdObjects[n]["texture"]
			  put gdObjects[n]["sprite_frames"] into f
			  if f is empty then return empty
			  return gdObjects[f]["t/" & gdObjects[n]["animation"] & "/" & gdObjects[n]["frame"]]
			end gdSprTex""");
		h("""
			-- A texture's picture: its path, an AtlasTexture's atlas's
			function gdTexPath t
			  global gdObjects
			  repeat 8 times
			    if char 1 of t is not "@" then return t
			    put gdObjects[t]["atlas"] into t
			  end repeat
			  return empty
			end gdTexPath""");
		h("""
			-- A texture's size: an AtlasTexture's region's
			function gdTexSize t
			  global gdObjects
			  if char 1 of t is "@" then
			    if item 3 of gdObjects[t]["region"] > 0 then return item 3 of gdObjects[t]["region"] & "," & item 4 of gdObjects[t]["region"]
			  end if
			  return gdPictureSize(gdTexPath(t))
			end gdTexSize""");
		h("""
			-- A node's sprite gone (the node freed or out of the tree)
			on gdUiDropSprite n
			  global gdObjects
			  if gdObjects[n]["@tl"] is not empty then gdTlDrop n
			  put gdObjects[n]["@emitter"] into s
			  if s is not empty then
			    put empty into gdObjects[n]["@emitter"]
			    put empty into gdObjects[n]["@emLook"]
			    put empty into gdObjects[n]["@emOn"]
			    try
			      delete emitter2D id s
			    end try
			  end if
			  put gdObjects[n]["@sprite"] into s
			  if s is empty then exit gdUiDropSprite
			  put empty into gdObjects[n]["@sprite"]
			  put empty into gdObjects[n]["@spriteLook"]
			  try
			    delete sprite id s
			  end try
			end gdUiDropSprite""");
		// ---- TileMapLayer: its cells kept in the node, drawn by one tileset2D and tileLayer2D for each source (§9.5)
		h("""
			-- set_cell(coords, source, atlas coords): the node's cells ("c,r" → "source,ax,ay"), and its tile layers' cell
			on gdTlSet n, c, s, a
			  global gdObjects
			  put round(item 1 of c) & "," & round(item 2 of c) into k
			  if s is empty or s < 0 or (item 1 of a) < 0 then
			    put empty into gdObjects[n]["@cells"][k]
			  else
			    if a is empty then put "0,0" into a
			    put s & "," & round(item 1 of a) & "," & round(item 2 of a) into gdObjects[n]["@cells"][k]
			  end if
			  if gdObjects[n]["@tl"] is not empty and gdObjects[n]["@tlBuild"] is not true then gdTlCell n, k
			end gdTlSet""");
		h("""
			on gdTlClear n
			  global gdObjects
			  put empty into gdObjects[n]["@cells"]
			  put true into gdObjects[n]["@tlBuild"]
			  gdNTouch n
			end gdTlClear""");
		h("""
			-- One cell into the tile layers (made again when it is out of them or its source has none)
			on gdTlCell n, k
			  global gdObjects
			  put item 1 of k - gdObjects[n]["@c0"] into c
			  put item 2 of k - gdObjects[n]["@r0"] into r
			  put gdObjects[n]["@cells"][k] into v
			  put v is empty into found
			  repeat for each line ln in gdObjects[n]["@tl"]
			    if v is not empty and item 1 of v is item 1 of ln then put true into found
			  end repeat
			  if not found or c < 0 or r < 0 or c >= gdObjects[n]["@cols"] or r >= gdObjects[n]["@rows"] then
			    put true into gdObjects[n]["@tlBuild"]
			    gdNTouch n
			    exit gdTlCell
			  end if
			  repeat for each line ln in gdObjects[n]["@tl"]
			    put 0 into t
			    if v is not empty then
			      if item 1 of v is item 1 of ln then put gdTlTile(n, v) into t
			    end if
			    set the tile of cell c,r of tileLayer2D id (item 2 of ln) to t
			  end repeat
			end gdTlCell""");
		h("""
			-- A cell's tile in its source's tileset2D (1 the picture's top left)
			function gdTlTile n, v
			  global gdObjects
			  put gdObjects[gdObjects[n]["tile_set"]]["@src"][item 1 of v] into src
			  put gdObjects[src]["@cols"] into cols
			  if cols is empty or cols < 1 then put 1 into cols
			  return (item 3 of v) * cols + (item 2 of v) + 1
			end gdTlTile""");
		h("""
			-- A source's tileset2D: made once, its picture the texture's stack icon at its own size
			function gdTsHz ts, s
			  global gdObjects
			  put gdObjects[ts]["@src"][s] into src
			  if src is empty then return empty
			  if gdObjects[src]["@hz"] is not empty then return gdObjects[src]["@hz"]
			  put gdTexPath(gdObjects[src]["texture"]) into p
			  put gdPictureTileIcon(p) into ic
			  if ic is empty then return empty
			  put gdObjects[src]["texture_region_size"] into rs
			  if rs is empty then put gdObjects[ts]["tile_size"] into rs
			  put max(1, round(item 1 of rs)) into tw
			  put max(1, round(item 2 of rs)) into th
			  spawn tileset2D from icon ic with size tw,th
			  put last word of it into t
			  put gdPictureSize(p) into ps
			  put max(1, (item 1 of ps) div tw) into gdObjects[src]["@cols"]
			  put t into gdObjects[src]["@hz"]
			  return t
			end gdTsHz""");
		h("""
			-- The node's tile layers made again: one for each source its cells use, as big as its cells and some room
			on gdTlBuild n
			  global gdObjects
			  gdTlDrop n
			  put false into gdObjects[n]["@tlBuild"]
			  put gdObjects[n]["tile_set"] into ts
			  if ts is empty then exit gdTlBuild
			  put empty into srcs
			  put 0 into c0
			  put 0 into r0
			  put 0 into c1
			  put 0 into r1
			  put gdObjects[n]["@cells"] into cells
			  repeat for each line k in the keys of cells
			    put cells[k] into v
			    if v is empty then next repeat
			    put min(c0, item 1 of k) into c0
			    put min(r0, item 2 of k) into r0
			    put max(c1, item 1 of k + 1) into c1
			    put max(r1, item 2 of k + 1) into r1
			    if not (item 1 of v is among the items of srcs) then put item 1 of v & "," after srcs
			  end repeat
			  if srcs is empty then exit gdTlBuild
			  put c1 - c0 + 8 into cols
			  put r1 - r0 + 8 into rows
			  put c0 into gdObjects[n]["@c0"]
			  put r0 into gdObjects[n]["@r0"]
			  put cols into gdObjects[n]["@cols"]
			  put rows into gdObjects[n]["@rows"]
			  repeat for each item s in srcs
			    put gdTsHz(ts, s) into tsid
			    if tsid is empty then next repeat
			    spawn card tileLayer2D with tileset2D id tsid size cols,rows
			    put last word of it into l
			    put s & "," & l & return after gdObjects[n]["@tl"]
			    put empty into csv
			    repeat with r = 0 to rows - 1
			      put empty into ln
			      repeat with c = 0 to cols - 1
			        put cells[(c + c0) & "," & (r + r0)] into v
			        put 0 into t
			        if v is not empty then
			          if item 1 of v is s then put gdTlTile(n, v) into t
			        end if
			        put t & "," after ln
			      end repeat
			      put ln & return after csv
			    end repeat
			    set the cells of tileLayer2D id l to csv
			    if gdObjects[n]["@depth"] is not empty then set the depth of tileLayer2D id l to gdObjects[n]["@depth"]
			  end repeat
			  put empty into gdObjects[n]["@tlLook"]
			end gdTlBuild""");
		h("""
			on gdTlDrop n
			  global gdObjects
			  repeat for each line ln in gdObjects[n]["@tl"]
			    try
			      delete tileLayer2D id (item 2 of ln)
			    end try
			  end repeat
			  put empty into gdObjects[n]["@tl"]
			  put empty into gdObjects[n]["@tlLook"]
			end gdTlDrop""");
		h("""
			-- The node's tile layers where the node is (on the stage: the camera moves them with the sprites), shown or not
			on gdUiTiles n, v, a
			  global gdObjects
			  if gdObjects[n]["@tl"] is empty or gdObjects[n]["@tlBuild"] is true then
			    if not v and gdObjects[n]["@tl"] is empty then exit gdUiTiles
			    gdTlBuild n
			  end if
			  put gdObjects[gdObjects[n]["tile_set"]]["tile_size"] into sz
			  put gdNXf(n) into m
			  put (item 5 of m + gdObjects[n]["@c0"] * item 1 of sz) & "," & (item 6 of m + gdObjects[n]["@r0"] * item 2 of sz) into o
			  put round(a * 100) into op
			  put o & "/" & v & "/" & op into lk
			  if lk is gdObjects[n]["@tlLook"] then exit gdUiTiles
			  put lk into gdObjects[n]["@tlLook"]
			  repeat for each line ln in gdObjects[n]["@tl"]
			    put item 2 of ln into l
			    set the origin of tileLayer2D id l to o
			    set the visible of tileLayer2D id l to v
			    set the opacity of tileLayer2D id l to op
			  end repeat
			end gdUiTiles""");
		h("""
			function gdTlKey c
			  return round(item 1 of c) & "," & round(item 2 of c)
			end gdTlKey""");
		h("""
			function gdTlSource n, c
			  global gdObjects
			  put gdObjects[n]["@cells"][gdTlKey(c)] into v
			  if v is empty then return -1
			  return item 1 of v
			end gdTlSource""");
		h("""
			function gdTlAtlas n, c
			  global gdObjects
			  put gdObjects[n]["@cells"][gdTlKey(c)] into v
			  if v is empty then return "-1,-1"
			  return item 2 to 3 of v
			end gdTlAtlas""");
		h("""
			function gdTlCellSize n
			  global gdObjects
			  put gdObjects[gdObjects[n]["tile_set"]]["tile_size"] into sz
			  if sz is empty then return "16,16"
			  return sz
			end gdTlCellSize""");
		h("""
			-- local_to_map(p): the cell a point of the node is in
			function gdTlToMap n, p
			  put gdTlCellSize(n) into sz
			  return gdFloor(item 1 of p / item 1 of sz) & "," & gdFloor(item 2 of p / item 2 of sz)
			end gdTlToMap""");
		h("""
			-- map_to_local(c): the middle of a cell in the node
			function gdTlToLocal n, c
			  put gdTlCellSize(n) into sz
			  return ((item 1 of c + 0.5) * item 1 of sz) & "," & ((item 2 of c + 0.5) * item 2 of sz)
			end gdTlToLocal""");
		h("""
			function gdTlUsed n
			  global gdObjects
			  put empty into r
			  put 0 into i
			  repeat for each line k in the keys of gdObjects[n]["@cells"]
			    if gdObjects[n]["@cells"][k] is empty then next repeat
			    put k into r[i]
			    add 1 to i
			  end repeat
			  return r
			end gdTlUsed""");
		h("""
			function gdTlUsedRect n
			  global gdObjects
			  put empty into c0
			  repeat for each line k in the keys of gdObjects[n]["@cells"]
			    if gdObjects[n]["@cells"][k] is empty then next repeat
			    if c0 is empty then
			      put item 1 of k into c0
			      put item 2 of k into r0
			      put item 1 of k into c1
			      put item 2 of k into r1
			    end if
			    put min(c0, item 1 of k) into c0
			    put min(r0, item 2 of k) into r0
			    put max(c1, item 1 of k) into c1
			    put max(r1, item 2 of k) into r1
			  end repeat
			  if c0 is empty then return "0,0,0,0"
			  return c0 & "," & r0 & "," & (c1 - c0 + 1) & "," & (r1 - r0 + 1)
			end gdTlUsedRect""");
		h("""
			-- TileSet.add_source(source, id): its id (the first free one when not given)
			function gdTsAddSource t, s, id
			  global gdObjects
			  if id is empty or id < 0 then
			    put 0 into id
			    repeat while gdObjects[t]["@src"][id] is not empty
			      add 1 to id
			    end repeat
			  end if
			  put s into gdObjects[t]["@src"][id]
			  put t into gdObjects[s]["@set"]
			  return id
			end gdTsAddSource""");
		h("""
			-- TileSetAtlasSource.get_tile_data(coords): the tile's data (its collision: @solid)
			function gdTsTileData s, a
			  global gdObjects, gdObjectCount
			  put round(item 1 of a) & "," & round(item 2 of a) into k
			  put gdObjects[s]["@data"][k] into d
			  if d is not empty then return d
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into d
			  put "TileData" into gdObjects[d]["@class"]
			  put d into gdObjects[s]["@data"][k]
			  return d
			end gdTsTileData""");
		// ---- bodies: CharacterBody2D.move_and_slide() against the solid tiles and the bodies' rectangles (§9.5)
		h("""
			-- Whether two collision layers share a bit
			function gdBitsMeet a, b
			  put a + 0 into a
			  put b + 0 into b
			  repeat 32 times
			    if a <= 0 or b <= 0 then return false
			    if a mod 2 = 1 and b mod 2 = 1 then return true
			    put a div 2 into a
			    put b div 2 into b
			  end repeat
			  return false
			end gdBitsMeet""");
		h("""
			-- A body's rectangle on the stage (left,top,right,bottom): its first CollisionShape2D's shape, else empty
			function gdBodyRect n
			  global gdObjects
			  repeat for each line k in gdObjects[n]["@kids"]
			    if gdObjects[k]["@class"] is not "CollisionShape2D" then next repeat
			    if gdObjects[k]["disabled"] is true then next repeat
			    put gdObjects[k]["shape"] into sh
			    if sh is empty then next repeat
			    put gdObjects[sh]["@class"] into sc
			    if sc is "RectangleShape2D" then
			      put gdObjects[sh]["size"] into sz
			    else if sc is "CircleShape2D" then
			      put 2 * gdObjects[sh]["radius"] into d
			      put d & "," & d into sz
			    else if sc is "CapsuleShape2D" then
			      put 2 * gdObjects[sh]["radius"] into d
			      put d & "," & max(d, gdObjects[sh]["height"]) into sz
			    else
			      next repeat
			    end if
			    put gdNGlobal(k) into g
			    return (item 1 of g - item 1 of sz / 2) & "," & (item 2 of g - item 2 of sz / 2) & "," & (item 1 of g + item 1 of sz / 2) & "," & (item 2 of g + item 2 of sz / 2)
			  end repeat
			  return empty
			end gdBodyRect""");
		// ---- areas: get_overlapping_areas()… by their shapes' rectangles (§12)
		h("""
			function gdRectsMeet a, b
			  return item 1 of a < item 3 of b and item 1 of b < item 3 of a and item 2 of a < item 4 of b and item 2 of b < item 4 of a
			end gdRectsMeet""");
		h("""
			-- The areas (kind "areas") or the bodies ("bodies") in the tree whose shapes meet the area's, on a layer its mask sees
			function gdAreaOverlaps n, kind
			  global gdObjects, gdAreas, gdBodies
			  put empty into r
			  if gdObjects[n]["monitoring"] is false then return r
			  put gdBodyRect(n) into rn
			  if rn is empty then return r
			  put gdObjects[n]["collision_mask"] into mk
			  if kind is "bodies" then
			    put gdBodies into ls
			  else
			    put gdAreas into ls
			    put empty into keep
			  end if
			  put 0 into j
			  repeat for each line o in ls
			    if o is empty or gdObjects[o]["@class"] is empty then next repeat
			    if kind is "areas" then put o & return after keep
			    if o is n then next repeat
			    if kind is "areas" and gdObjects[o]["monitorable"] is false then next repeat
			    if not gdBitsMeet(gdObjects[o]["collision_layer"], mk) then next repeat
			    put gdBodyRect(o) into ro
			    if ro is empty or not gdRectsMeet(rn, ro) then next repeat
			    if not gdNInTree(o) then next repeat
			    put o into r[j]
			    add 1 to j
			  end repeat
			  if kind is "areas" then put keep into gdAreas
			  return r
			end gdAreaOverlaps""");
		h("""
			-- overlaps_area(o), overlaps_body(o)
			function gdAreaMeets n, o
			  global gdObjects
			  if o is empty or gdObjects[o]["@class"] is empty then return false
			  if not gdBitsMeet(gdObjects[o]["collision_layer"], gdObjects[n]["collision_mask"]) then return false
			  put gdBodyRect(n) into rn
			  put gdBodyRect(o) into ro
			  if rn is empty or ro is empty then return false
			  return gdRectsMeet(rn, ro)
			end gdAreaMeets""");
		h("""
			-- What may stop a body moving from r by dx,dy: lines of left,top,right,bottom,the node (solid tiles, other bodies)
			function gdBodySolids n, r, dx, dy
			  global gdObjects, gdBodies, gdTileNodes
			  put gdObjects[n]["collision_mask"] into mk
			  if mk is empty then put 1 into mk
			  put min(item 1 of r, item 1 of r + dx) into ll
			  put max(item 3 of r, item 3 of r + dx) into rr
			  put min(item 2 of r, item 2 of r + dy) into tt
			  put max(item 4 of r, item 4 of r + dy) into bb
			  put empty into out
			  repeat for each line t in gdTileNodes
			    if gdObjects[t]["@class"] is empty or gdObjects[t]["collision_enabled"] is false then next repeat
			    put gdObjects[t]["tile_set"] into ts
			    if ts is empty then next repeat
			    put gdObjects[ts]["@physLayer"] into pl
			    if pl is empty then put 1 into pl
			    if not gdBitsMeet(pl, mk) then next repeat
			    if not gdNInTree(t) then next repeat
			    put gdObjects[ts]["tile_size"] into sz
			    put item 1 of sz into tw
			    put item 2 of sz into th
			    put gdNGlobal(t) into g
			    put gdFloor((ll - item 1 of g) / tw) into ca
			    put gdFloor((rr - item 1 of g - 0.001) / tw) into cb
			    put gdFloor((tt - item 2 of g) / th) into ra
			    put gdFloor((bb - item 2 of g - 0.001) / th) into rb
			    repeat with cr = ra to rb
			      repeat with cc = ca to cb
			        put gdObjects[t]["@cells"][cc & "," & cr] into v
			        if v is empty then next repeat
			        put gdObjects[ts]["@src"][item 1 of v] into src
			        put gdObjects[src]["@data"][item 2 to 3 of v] into d
			        if gdObjects[d]["@solid"] is not true then next repeat
			        put item 1 of g + cc * tw into x
			        put item 2 of g + cr * th into y
			        put x & "," & y & "," & (x + tw) & "," & (y + th) & "," & t & return after out
			      end repeat
			    end repeat
			  end repeat
			  repeat for each line b in gdBodies
			    if b is n or gdObjects[b]["@class"] is empty then next repeat
			    put gdObjects[b]["collision_layer"] into bl
			    if bl is empty then put 1 into bl
			    if not gdBitsMeet(bl, mk) then next repeat
			    if not gdNInTree(b) then next repeat
			    put gdBodyRect(b) into q
			    if q is empty then next repeat
			    if item 3 of q < ll or item 1 of q > rr or item 4 of q < tt or item 2 of q > bb then next repeat
			    put q & "," & b & return after out
			  end repeat
			  return out
			end gdBodySolids""");
		h("""
			-- move_and_slide(): by velocity × the step's time, x then y, stopped at what is solid to it (the speed that way 0);
			-- on the floor, a wall, the ceiling and the collisions kept for is_on_floor()… and get_slide_collision()
			on gdBodyMove n
			  global gdObjects, gdDt
			  if gdObjects[n]["@class"] is empty then exit gdBodyMove
			  if gdObjects[n]["@3d"] is true then
			    gd3BodyMove n
			    exit gdBodyMove
			  end if
			  put gdObjects[n]["velocity"] into v
			  if v is empty then put "0,0" into v
			  put gdDt into dt
			  if dt is not a number then put 1 / 60 into dt
			  put (item 1 of v) * dt into dx
			  put (item 2 of v) * dt into dy
			  put empty into hx
			  put empty into hy
			  put empty into nx
			  put empty into ny
			  put gdBodyRect(n) into r
			  if r is not empty then
			    put gdBodySolids(n, r, dx, dy) into ss
			    if dx is not 0 then
			      repeat for each line s in ss
			        if item 2 of s >= item 4 of r - 0.01 or item 4 of s <= item 2 of r + 0.01 then next repeat
			        if dx > 0 and item 3 of r <= item 1 of s + 0.01 and item 3 of r + dx > item 1 of s then
			          put max(0, item 1 of s - item 3 of r) into dx
			          put "-1,0" into nx
			          put item 5 of s into hx
			        else if dx < 0 and item 1 of r >= item 3 of s - 0.01 and item 1 of r + dx < item 3 of s then
			          put min(0, item 3 of s - item 1 of r) into dx
			          put "1,0" into nx
			          put item 5 of s into hx
			        end if
			      end repeat
			      if hx is not empty then put 0 into item 1 of v
			    end if
			    if dy is not 0 then
			      put item 1 of r + dx into l
			      put item 3 of r + dx into rr
			      repeat for each line s in ss
			        if item 1 of s >= rr - 0.01 or item 3 of s <= l + 0.01 then next repeat
			        if dy > 0 and item 4 of r <= item 2 of s + 0.01 and item 4 of r + dy > item 2 of s then
			          put max(0, item 2 of s - item 4 of r) into dy
			          put "0,-1" into ny
			          put item 5 of s into hy
			        else if dy < 0 and item 2 of r >= item 4 of s - 0.01 and item 2 of r + dy < item 4 of s then
			          put min(0, item 4 of s - item 2 of r) into dy
			          put "0,1" into ny
			          put item 5 of s into hy
			        end if
			      end repeat
			      if hy is not empty then put 0 into item 2 of v
			    end if
			  end if
			  put gdObjects[n]["position"] into p
			  gdNSet n, "position", (item 1 of p + dx) & "," & (item 2 of p + dy)
			  put v into gdObjects[n]["velocity"]
			  put hx is not empty into gdObjects[n]["@wall"]
			  put nx into gdObjects[n]["@wallNormal"]
			  put ny is "0,-1" into gdObjects[n]["@floor"]
			  put ny is "0,1" into gdObjects[n]["@ceiling"]
			  put empty into hits
			  if hx is not empty then put gdBodyHit(n, "x", nx, hx) & return after hits
			  if hy is not empty then put gdBodyHit(n, "y", ny, hy) & return after hits
			  put hits into gdObjects[n]["@hits"]
			  put dx & "," & dy into gdObjects[n]["@moved"]
			end gdBodyMove""");
		h("""
			-- A slide's collision (KinematicCollision2D): the body's own two, used again at each move
			function gdBodyHit n, w, nm, o
			  global gdObjects, gdObjectCount
			  put gdObjects[n]["@hit" & w] into h
			  if h is empty then
			    add 1 to gdObjectCount
			    put "@" & gdObjectCount into h
			    put "KinematicCollision2D" into gdObjects[h]["@class"]
			    put h into gdObjects[n]["@hit" & w]
			  end if
			  put nm into gdObjects[h]["normal"]
			  put o into gdObjects[h]["collider"]
			  put gdNGlobal(n) into gdObjects[h]["position"]
			  return h
			end gdBodyHit""");
		h("""
			function gdBodyMoved n
			  global gdObjects
			  gdBodyMove n
			  return gdObjects[n]["@hits"] is not empty
			end gdBodyMoved""");
		h("""
			function gdBodyLastHit n
			  global gdObjects
			  put gdObjects[n]["@hits"] into hs
			  if hs is empty then return empty
			  return line (the number of lines of hs) of hs
			end gdBodyLastHit""");
		h("""
			-- has_method(name): whether the node's script is one of the classes with that function
			function gdNScriptIn x, l
			  global gdObjects
			  if x is empty or char 1 of x is not "@" then return false
			  return gdObjects[x]["@script"] is among the items of l
			end gdNScriptIn""");
		h("""
			-- The card's sprite layer among the nodes' parts: under those of the nodes drawn after the first sprite (spriteLayer:
			-- the card's parts under it); each sprite's depth its place in the drawing order
			on gdUiSpriteLayer ord
			  global gdObjects, gdDrawOwner, gdDrawSPool, gdDrawTPool, gdDrawPools, gdDrawOf
			  put false into after
			  put 0 into over
			  put 0 into i
			  repeat for each line k in ord
			    add 1 to i
			    if char 1 of k is "@" then
			      put gdObjects[k]["@class"] into c
			      if c is "AnimatedSprite2D" or c is "CPUParticles2D" or c is "TileMapLayer" or (c is "Sprite2D" and gdObjects[k]["@made"] is "sprite") then
			        put true into after
			        if gdObjects[k]["@depth"] is not i then
			          put i into gdObjects[k]["@depth"]
			          if gdObjects[k]["@sprite"] is not empty then set the depth of sprite id (gdObjects[k]["@sprite"]) to i
			          if gdObjects[k]["@emitter"] is not empty then set the depth of emitter2D id (gdObjects[k]["@emitter"]) to i
			          repeat for each line ln in gdObjects[k]["@tl"]
			            set the depth of tileLayer2D id (item 2 of ln) to i
			          end repeat
			        end if
			        next repeat
			      end if
			    end if
			    if not after then next repeat
			    if char 1 of k is "@" then
			      repeat for each item w in "@shape,@shape2,@icon,@field"
			        if gdObjects[k][w] is not empty then add 1 to over
			      end repeat
			    end if
			    if gdDrawOf[k] is true then
			      if k is gdDrawOwner then add gdDrawSPool + gdDrawTPool to over
			      else add gdDrawPools[k]["SPool"] + gdDrawPools[k]["TPool"] to over
			    end if
			  end repeat
			  if not after then exit gdUiSpriteLayer
			  put the number of card buttons + the number of card fields + the number of card shapes - over into n
			  if the spriteLayer of this card is not n then set the spriteLayer of this card to n
			end gdUiSpriteLayer""");
		h("""
			-- SpriteFrames.new(): its animations (lines), each one's frames ("t/" texture, "d/" duration), speed and loop;
			-- "default" there at first, as Godot's
			function gdFramesNew
			  global gdObjects, gdObjectCount
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into o
			  put "SpriteFrames" into gdObjects[o]["@class"]
			  gdFrAdd o, "default"
			  return o
			end gdFramesNew""");
		h("""
			on gdFrAdd f, a
			  global gdObjects
			  if gdFrHas(f, a) then exit gdFrAdd
			  put gdObjects[f]["@anims"] & a & return into gdObjects[f]["@anims"]
			  put 0 into gdObjects[f]["n/" & a]
			  put 5 into gdObjects[f]["fps/" & a]
			  put true into gdObjects[f]["loop/" & a]
			end gdFrAdd""");
		h("""
			-- An AtlasTexture of a .tres file: its picture and region
			function gdAtlasMake p, rg
			  global gdObjects
			  put gdMatNew("AtlasTexture") into t
			  put p into gdObjects[t]["atlas"]
			  if rg is not empty then put rg into gdObjects[t]["region"]
			  return t
			end gdAtlasMake""");
		h("""
			function gdFrHas f, a
			  global gdObjects
			  return (return & gdObjects[f]["@anims"]) contains (return & a & return)
			end gdFrHas""");
		h("""
			on gdFrRemove f, a
			  global gdObjects
			  put empty into r
			  repeat for each line k in gdObjects[f]["@anims"]
			    if k is not empty and k is not (a) then put k & return after r
			  end repeat
			  put r into gdObjects[f]["@anims"]
			  put empty into gdObjects[f]["n/" & a]
			end gdFrRemove""");
		h("""
			on gdFrClear f, a
			  global gdObjects
			  if gdFrHas(f, a) then put 0 into gdObjects[f]["n/" & a]
			end gdFrClear""");
		h("""
			-- add_frame(animation, texture, duration, at): at -1 the end
			on gdFrFrame f, a, t, d, at
			  global gdObjects
			  if not gdFrHas(f, a) then exit gdFrFrame
			  if d is empty or d <= 0 then put 1 into d
			  put gdObjects[f]["n/" & a] + 0 into n
			  if at is empty or at < 0 or at > n then put n into at
			  repeat with i = n down to at + 1
			    put gdObjects[f]["t/" & a & "/" & (i - 1)] into gdObjects[f]["t/" & a & "/" & i]
			    put gdObjects[f]["d/" & a & "/" & (i - 1)] into gdObjects[f]["d/" & a & "/" & i]
			  end repeat
			  put t into gdObjects[f]["t/" & a & "/" & at]
			  put d into gdObjects[f]["d/" & a & "/" & at]
			  put n + 1 into gdObjects[f]["n/" & a]
			end gdFrFrame""");
		h("""
			function gdFrCount f, a
			  global gdObjects
			  return gdObjects[f]["n/" & a] + 0
			end gdFrCount""");
		h("""
			function gdFrNames f
			  global gdObjects
			  put empty into r
			  put 0 into i
			  repeat for each line k in gdObjects[f]["@anims"]
			    if k is empty then next repeat
			    put k into r[i]
			    add 1 to i
			  end repeat
			  return r
			end gdFrNames""");
		h("""
			-- play(animation, speed, from_end): the animation from its start (another one, or this one ended), played from now on
			on gdNPlay n, a, cs, fromEnd
			  global gdObjects, gdSprPlaying
			  if n is empty or char 1 of n is not "@" then exit gdNPlay
			  if gdObjects[n]["@class"] is not "AnimatedSprite2D" then exit gdNPlay
			  if a is empty then put gdObjects[n]["animation"] into a
			  if cs is empty then put 1 into cs
			  put cs into gdObjects[n]["@speed"]
			  put max(0, gdFrCount(gdObjects[n]["sprite_frames"], a) - 1) into last
			  if a is not gdObjects[n]["animation"] then
			    put a into gdObjects[n]["animation"]
			    if fromEnd is true then gdNFrame n, last, 1
			    else gdNFrame n, 0, 0
			  else if fromEnd is not true and cs > 0 and gdObjects[n]["frame"] >= last and gdObjects[n]["frame_progress"] >= 1 then
			    gdNFrame n, 0, 0
			  end if
			  put true into gdObjects[n]["@playing"]
			  put n & return after gdSprPlaying
			  gdNTouch n
			end gdNPlay""");
		h("""
			-- stop() (reset: back to its first frame) and pause()
			on gdNStop n, reset
			  global gdObjects
			  if n is empty or char 1 of n is not "@" then exit gdNStop
			  if gdObjects[n]["@class"] is not "AnimatedSprite2D" then exit gdNStop
			  put false into gdObjects[n]["@playing"]
			  if reset then
			    put 1 into gdObjects[n]["@speed"]
			    gdNFrame n, 0, 0
			  end if
			end gdNStop""");
		h("""
			function gdNPlaying n
			  global gdObjects
			  if n is empty or char 1 of n is not "@" then return false
			  return gdObjects[n]["@playing"] is true
			end gdNPlaying""");
		h("""
			-- set_frame_and_progress: the frame (kept among the animation's), frame_changed when it is another
			on gdNFrame n, fr, pr
			  global gdObjects
			  if n is empty or char 1 of n is not "@" then exit gdNFrame
			  put gdFrCount(gdObjects[n]["sprite_frames"], gdObjects[n]["animation"]) into cnt
			  put round(fr) into fr
			  if fr < 0 then put 0 into fr
			  else if cnt > 0 and fr > cnt - 1 then put cnt - 1 into fr
			  put gdObjects[n]["frame"] is not fr into ch
			  put fr into gdObjects[n]["frame"]
			  if pr is empty then put 0 into pr
			  put pr into gdObjects[n]["frame_progress"]
			  if not ch then exit gdNFrame
			  gdNTouch n
			  gdNEmit n, "frame_changed"
			end gdNFrame""");
		h("""
			-- An AnimatedSprite2D's animation, frame or frames set: Godot's set_animation, set_frame, set_sprite_frames
			on gdSprSet n, p, v
			  global gdObjects, gdUiRestack
			  if p is "frame" then
			    gdNFrame n, v, 0
			  else if p is "animation" then
			    if v is gdObjects[n]["animation"] then exit gdSprSet
			    put v into gdObjects[n]["animation"]
			    if gdObjects[n]["@speed"] < 0 then gdNFrame n, gdFrCount(gdObjects[n]["sprite_frames"], v) - 1, 1
			    else gdNFrame n, 0, 0
			  else
			    put v into gdObjects[n]["sprite_frames"]
			    if v is not empty then
			      if not gdFrHas(v, gdObjects[n]["animation"]) then put line 1 of gdObjects[v]["@anims"] into gdObjects[n]["animation"]
			    end if
			    gdNFrame n, gdObjects[n]["frame"], gdObjects[n]["frame_progress"]
			  end if
			  put true into gdUiRestack
			  gdNTouch n
			end gdSprSet""");
		h("""
			-- Each step: the AnimatedSprite2D nodes playing go on through their frames (frame_changed, animation_looped,
			-- animation_finished as Godot sends them)
			on gdSpriteStep dt
			  global gdObjects, gdSprPlaying
			  if gdSprPlaying is empty then exit gdSpriteStep
			  put gdSprPlaying into ps
			  put empty into seen
			  repeat for each line n in ps
			    if n is empty or seen[n] is true then next repeat
			    put true into seen[n]
			    if gdObjects[n]["@playing"] is not true then next repeat
			    if gdNInTree(n) then gdSprAdvance n, dt
			  end repeat
			  -- (those still playing kept, those played meanwhile too)
			  put empty into seen
			  put empty into keep
			  repeat for each line n in gdSprPlaying
			    if n is empty or seen[n] is true then next repeat
			    put true into seen[n]
			    if gdObjects[n]["@playing"] is true then put n & return after keep
			  end repeat
			  put keep into gdSprPlaying
			end gdSpriteStep""");
		h("""
			on gdSprAdvance n, dt
			  global gdObjects
			  put gdObjects[n]["sprite_frames"] into f
			  if f is empty then exit gdSprAdvance
			  put gdObjects[n]["animation"] into a
			  put gdFrCount(f, a) into cnt
			  if cnt < 1 then exit gdSprAdvance
			  put gdObjects[n]["speed_scale"] into sc
			  if sc is empty then put 1 into sc
			  put gdObjects[n]["@speed"] into cs
			  if cs is empty then put 1 into cs
			  put gdObjects[f]["fps/" & a] * sc * cs into sp
			  if sp <= 0 then exit gdSprAdvance
			  put dt into left
			  repeat 256 times
			    if left <= 0 then exit repeat
			    put gdObjects[n]["frame"] + 0 into fr
			    put gdObjects[n]["frame_progress"] + 0 into pr
			    if pr >= 1 then
			      if fr >= cnt - 1 then
			        if gdObjects[f]["loop/" & a] is not true then
			          put cnt - 1 into gdObjects[n]["frame"]
			          put false into gdObjects[n]["@playing"]
			          gdNEmit n, "animation_finished"
			          exit gdSprAdvance
			        end if
			        put 0 into gdObjects[n]["frame"]
			        put 0 into gdObjects[n]["frame_progress"]
			        gdNTouch n
			        gdNEmit n, "animation_looped"
			      else
			        put fr + 1 into gdObjects[n]["frame"]
			        put 0 into gdObjects[n]["frame_progress"]
			        gdNTouch n
			      end if
			      gdNEmit n, "frame_changed"
			      -- (what the signals did: another animation, stopped)
			      if gdObjects[n]["@playing"] is not true or gdObjects[n]["animation"] is not (a) then exit gdSprAdvance
			      put gdObjects[n]["frame"] + 0 into fr
			      put gdObjects[n]["frame_progress"] + 0 into pr
			    end if
			    put gdObjects[f]["d/" & a & "/" & fr] into d
			    if d is empty or d <= 0 then put 1 into d
			    put sp / d into ab
			    put (1 - pr) / ab into need
			    if need <= left then
			      put 1 into gdObjects[n]["frame_progress"]
			      subtract need from left
			    else
			      put pr + left * ab into gdObjects[n]["frame_progress"]
			      put 0 into left
			    end if
			  end repeat
			end gdSprAdvance""");
		h("""
			-- A text in a rectangle: a spawned field, transparent; ha 0 left, 1 centre, 2 right; va 0 top, 1 middle, 2 bottom
			on gdUiText n, x, y, w, h, t, font, size, col, ha, va, wrap, v, a, locked
			  global gdObjects
			  -- (hidden before: shown again below, even when its text or look changed meanwhile)
			  put gdObjects[n]["@fieldRect"] is "hidden" into wasHidden
			  put gdObjects[n]["@field"] into f
			  if f is empty then
			    spawn field
			    put word 4 of it into f
			    put f into gdObjects[n]["@field"]
			    put empty into gdObjects[n]["@fieldLook"]
			    put empty into gdObjects[n]["@fieldText"]
			    put empty into gdObjects[n]["@fieldRect"]
			    set the style of card field id f to transparent
			    set the fixedLineHeight of card field id f to true
			    set the lockText of card field id f to locked
			  end if
			  put max(1, round(size)) into size
			  if ha is 1 then put "center" into al
			  else if ha is 2 then put "right" into al
			  else put "left" into al
			  put wrap is not empty and wrap is not 0 and wrap is not false into wr
			  put gdColor255(col) into c255
			  put gdFontOf(font) & "|" & size & "|" & item 1 to 3 of c255 & "|" & al & "|" & wr into k
			  if gdObjects[n]["@fieldLook"] is not k then
			    put k into gdObjects[n]["@fieldLook"]
			    set the textFont of card field id f to gdFontOf(font)
			    set the textSize of card field id f to size
			    set the textHeight of card field id f to round(size * 1.3)
			    set the textColor of card field id f to item 1 to 3 of c255
			    set the textAlign of card field id f to al
			    set the dontWrap of card field id f to not wr
			    put empty into gdObjects[n]["@fieldRect"]
			  end if
			  if gdObjects[n]["@fieldText"] is not t then
			    put t into gdObjects[n]["@fieldText"]
			    put t into card field id f
			    put empty into gdObjects[n]["@fieldRect"]
			  end if
			  -- (a field's text starts a few points inside it)
			  put round(x) - 4 into l
			  put max(round(x + w) + 4, l + 8) into r
			  put round(y) - 3 into tp
			  if v then put x & "," & y & "," & w & "," & h & "," & va & "|" & round((1 - a * item 4 of c255 / 255) * 100) into k
			  else put "hidden" into k
			  if gdObjects[n]["@fieldRect"] is k then exit gdUiText
			  put gdObjects[n]["@fieldRect"] into was
			  put k into gdObjects[n]["@fieldRect"]
			  if not v then
			    set the visible of card field id f to false
			    exit gdUiText
			  end if
			  set the rect of card field id f to l & "," & tp & "," & r & "," & max(tp + 8, round(y + h) + 3)
			  put the formattedWidth of card field id f into fw
			  put max(0, fw - 8) into gdObjects[n]["@textW"]
			  if not wr and fw > r - l then
			    -- (a line longer than the control makes it wider to the right, as Godot's least size does)
			    put l + fw into r
			  end if
			  put the formattedHeight of card field id f into fh
			  if va is 1 then put round(y + (h - fh) / 2) - 1 into tp
			  else if va is 2 then put round(y + h - fh) + 1 into tp
			  set the rect of card field id f to l & "," & tp & "," & r & "," & max(tp + 8, tp + fh + 4, round(y + h) + 3)
			  set the blendingLevel of card field id f to round((1 - a * item 4 of c255 / 255) * 100)
			  if was is "hidden" or wasHidden then set the visible of card field id f to true
			end gdUiText""");
		h("""
			function gdUiEdited n
			  global gdObjects
			  put gdObjects[n]["@field"] into f
			  if f is empty then return gdObjects[n]["text"]
			  return card field id f
			end gdUiEdited""");
		// ---- AnimationPlayer (GODOT-NODES-SPEC-ja.md §12): animations made in code, their value tracks played each frame
		// (an animation: "@n" tracks; track i: "path/i" a node's property by its path, "kt/i" its keys' times in order, "v/i/k" the k-th
		// key's value, "in/i" its interpolation; a library: "a/<name>" its animations; a player: "@lib/<name>" its libraries)
		h("""
			function gdAnimNew
			  global gdObjects, gdObjectCount
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into a
			  put "Animation" into gdObjects[a]["@class"]
			  put 1 into gdObjects[a]["length"]
			  put 0 into gdObjects[a]["loop_mode"]
			  put 0 into gdObjects[a]["@n"]
			  return a
			end gdAnimNew""");
		h("""
			function gdAnimLibNew
			  global gdObjects, gdObjectCount
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into l
			  put "AnimationLibrary" into gdObjects[l]["@class"]
			  return l
			end gdAnimLibNew""");
		h("""
			function gdAnimAddTrack a
			  global gdObjects
			  put gdObjects[a]["@n"] + 0 into i
			  put i + 1 into gdObjects[a]["@n"]
			  put empty into gdObjects[a]["path/" & i]
			  put empty into gdObjects[a]["kt/" & i]
			  put 1 into gdObjects[a]["in/" & i]
			  return i
			end gdAnimAddTrack""");
		h("""
			on gdAnimTrackPath a, i, p
			  global gdObjects
			  put p into gdObjects[a]["path/" & i]
			end gdAnimTrackPath""");
		h("""
			function gdAnimFind a, p
			  global gdObjects
			  repeat with i = 0 to gdObjects[a]["@n"] - 1
			    if gdObjects[a]["path/" & i] is p then return i
			  end repeat
			  return -1
			end gdAnimFind""");
		h("""
			function gdAnimKeyCount a, i
			  global gdObjects
			  return the number of items of gdObjects[a]["kt/" & i]
			end gdAnimKeyCount""");
		h("""
			-- A key put in time order (one at the same time replaced)
			on gdAnimKey a, i, t, v
			  global gdObjects
			  put gdObjects[a]["kt/" & i] into ts
			  put the number of items of ts into n
			  put n + 1 into j
			  if n > 0 and t <= item n of ts then
			    repeat with k = 1 to n
			      if item k of ts >= t then
			        put k into j
			        exit repeat
			      end if
			    end repeat
			  end if
			  if j <= n and item j of ts = t then
			    put v into gdObjects[a]["v/" & i & "/" & j]
			    exit gdAnimKey
			  end if
			  repeat with k = n down to j
			    put gdObjects[a]["v/" & i & "/" & k] into gdObjects[a]["v/" & i & "/" & (k + 1)]
			  end repeat
			  put v into gdObjects[a]["v/" & i & "/" & j]
			  if n is 0 then put t into ts
			  else if j > n then put "," & t after ts
			  else put t & "," before item j of ts
			  put ts into gdObjects[a]["kt/" & i]
			end gdAnimKey""");
		h("""
			on gdAnimKeyValue a, i, k, v
			  global gdObjects
			  if k < 0 or k >= the number of items of gdObjects[a]["kt/" & i] then exit gdAnimKeyValue
			  put v into gdObjects[a]["v/" & i & "/" & (k + 1)]
			end gdAnimKeyValue""");
		h("""
			on gdAnimRemoveTrack a, i
			  global gdObjects
			  put gdObjects[a]["@n"] into n
			  if i < 0 or i >= n then exit gdAnimRemoveTrack
			  repeat with t = i to n - 2
			    put t + 1 into u
			    put gdObjects[a]["path/" & u] into gdObjects[a]["path/" & t]
			    put gdObjects[a]["kt/" & u] into gdObjects[a]["kt/" & t]
			    put gdObjects[a]["in/" & u] into gdObjects[a]["in/" & t]
			    repeat with k = 1 to the number of items of gdObjects[a]["kt/" & u]
			      put gdObjects[a]["v/" & u & "/" & k] into gdObjects[a]["v/" & t & "/" & k]
			    end repeat
			  end repeat
			  put n - 1 into gdObjects[a]["@n"]
			  put empty into gdObjects[a]["path/" & (n - 1)]
			  put empty into gdObjects[a]["kt/" & (n - 1)]
			end gdAnimRemoveTrack""");
		h("""
			on gdAnimClear a
			  global gdObjects
			  put 0 into gdObjects[a]["@n"]
			end gdAnimClear""");
		h("""
			-- A library's animation by its name (empty: taken out)
			on gdAnimLibAdd l, nm, a
			  global gdObjects
			  put empty into r
			  repeat for each line k in gdObjects[l]["@names"]
			    if k is not nm then put k & return after r
			  end repeat
			  if a is not empty then put nm & return after r
			  put r into gdObjects[l]["@names"]
			  put a into gdObjects[l]["a/" & nm]
			end gdAnimLibAdd""");
		h("""
			function gdAnimLibNames l
			  global gdObjects
			  put empty into r
			  put 0 into i
			  repeat for each line k in gdObjects[l]["@names"]
			    put k into r[i]
			    add 1 to i
			  end repeat
			  return r
			end gdAnimLibNames""");
		h("""
			-- A player's library by its name (empty: taken out)
			on gdAnimLibPut p, nm, l
			  global gdObjects
			  put empty into r
			  repeat for each line k in gdObjects[p]["@libs"]
			    if k is not nm then put k & return after r
			  end repeat
			  if l is not empty then put nm & return after r
			  put r into gdObjects[p]["@libs"]
			  put l into gdObjects[p]["@lib/" & nm]
			end gdAnimLibPut""");
		h("""
			function gdAnimLibOf p, nm
			  global gdObjects
			  return gdObjects[p]["@lib/" & nm]
			end gdAnimLibOf""");
		h("""
			-- A player's animation by its name: "walk" in the library "", "moves/walk" in "moves"
			function gdAnimOf p, nm
			  global gdObjects
			  if nm is empty then return empty
			  put offset("/", nm) into s
			  if s is 0 then
			    put gdObjects[p]["@lib/"] into l
			  else
			    put gdObjects[p]["@lib/" & char 1 to s - 1 of nm] into l
			    delete char 1 to s of nm
			  end if
			  if l is empty then return empty
			  return gdObjects[l]["a/" & nm]
			end gdAnimOf""");
		h("""
			function gdAnimNames p
			  global gdObjects
			  put empty into r
			  put 0 into i
			  repeat for each line b in gdObjects[p]["@libs"]
			    repeat for each line k in gdObjects[gdObjects[p]["@lib/" & b]]["@names"]
			      if b is empty then put k into r[i]
			      else put b & "/" & k into r[i]
			      add 1 to i
			    end repeat
			  end repeat
			  return r
			end gdAnimNames""");
		h("""
			function gdAnimLength p
			  global gdObjects
			  put gdObjects[p]["@from"] into a
			  if a is empty then return 0
			  return gdObjects[a]["length"]
			end gdAnimLength""");
		h("""
			on gdAnimList p
			  global gdObjects, gdAnims
			  if gdObjects[p]["@listed"] is true then exit gdAnimList
			  put true into gdObjects[p]["@listed"]
			  put p & return after gdAnims
			end gdAnimList""");
		h("""
			-- play(name, speed): another animation from its start (its end backwards); the same one goes on, or from its start once it ended
			on gdAnimPlay p, nm, sp
			  global gdObjects
			  if nm is empty then put gdObjects[p]["assigned_animation"] into nm
			  put gdAnimOf(p, nm) into a
			  if a is empty then exit gdAnimPlay
			  if sp is empty then put 1 into sp
			  put gdObjects[a]["length"] into len
			  if nm is not gdObjects[p]["assigned_animation"] then
			    put nm into gdObjects[p]["assigned_animation"]
			    put 0 into gdObjects[p]["current_animation_position"]
			    if sp < 0 then
			      put len into gdObjects[p]["current_animation_position"]
			    end if
			  else
			    put gdObjects[p]["current_animation_position"] into pos
			    if sp < 0 and pos <= 0 then put len into gdObjects[p]["current_animation_position"]
			    else if sp >= 0 and pos >= len then put 0 into gdObjects[p]["current_animation_position"]
			    else if gdObjects[p]["@play"] is true and gdObjects[p]["@from"] = a then exit gdAnimPlay
			  end if
			  put a into gdObjects[p]["@from"]
			  put sp into gdObjects[p]["@speed"]
			  put nm into gdObjects[p]["current_animation"]
			  put true into gdObjects[p]["@play"]
			  put true into gdObjects[p]["@start"]
			  -- (its values put again as it starts, as Godot does: one changed since the last time it played, a one-shot burst's emitting)
			  repeat with i = 0 to gdObjects[a]["@n"] - 1
			    put empty into gdObjects[p]["@v/" & gdObjects[a]["path/" & i]]
			  end repeat
			  gdAnimList p
			end gdAnimPlay""");
		h("""
			-- stop(keep_state): back to the start, its values put there unless kept
			on gdAnimStop p, keep
			  global gdObjects
			  put gdObjects[p]["@from"] into a
			  put 0 into gdObjects[p]["current_animation_position"]
			  if a is not empty and keep is not true then gdAnimApply p, a, 0
			  put empty into gdObjects[p]["@from"]
			  put false into gdObjects[p]["@play"]
			  put empty into gdObjects[p]["current_animation"]
			  put 1 into gdObjects[p]["@speed"]
			  put empty into gdObjects[p]["@queue"]
			end gdAnimStop""");
		h("""
			on gdAnimPause p
			  global gdObjects
			  put false into gdObjects[p]["@play"]
			  put empty into gdObjects[p]["current_animation"]
			end gdAnimPause""");
		h("""
			on gdAnimQueue p, nm
			  global gdObjects
			  if nm is empty then put empty into gdObjects[p]["@queue"]
			  else put nm & return after gdObjects[p]["@queue"]
			end gdAnimQueue""");
		h("""
			-- seek(t, update): the place in the animation, its values put there now when update
			on gdAnimSeek p, t, upd
			  global gdObjects
			  put gdObjects[p]["@from"] into a
			  if a is empty then
			    put gdAnimOf(p, gdObjects[p]["assigned_animation"]) into a
			    if a is empty then exit gdAnimSeek
			    put a into gdObjects[p]["@from"]
			  end if
			  put t into gdObjects[p]["current_animation_position"]
			  if upd is true then
			    put false into gdObjects[p]["@start"]
			    gdAnimApply p, a, t
			  end if
			end gdAnimSeek""");
		h("""
			-- advance(dt): moved by dt now (playing or not), its values put there
			on gdAnimAdvance p, dt
			  global gdObjects
			  if gdObjects[p]["@from"] is empty then exit gdAnimAdvance
			  gdAnimMove p, dt * gdAnimSpeed(p)
			end gdAnimAdvance""");
		h("""
			function gdAnimSpeed p
			  global gdObjects
			  put gdObjects[p]["speed_scale"] into s
			  if s is empty then put 1 into s
			  put gdObjects[p]["@speed"] into s2
			  if s2 is empty then put 1 into s2
			  return s * s2
			end gdAnimSpeed""");
		h("""
			-- Each frame: the players playing moved by the frame's time
			on gdAnimStep dt
			  global gdObjects, gdAnims
			  if gdAnims is empty then exit gdAnimStep
			  put gdAnims into ps
			  put empty into gdAnims
			  repeat for each line p in ps
			    if p is empty or gdObjects[p]["@class"] is empty then next repeat
			    if gdObjects[p]["@play"] is not true then
			      put false into gdObjects[p]["@listed"]
			      next repeat
			    end if
			    put p & return after gdAnims
			    try
			      gdAnimMove p, dt * gdAnimSpeed(p)
			    catch gdErr
			      gdFailed "AnimationPlayer", gdErr
			    end try
			  end repeat
			end gdAnimStep""");
		h("""
			-- The player moved by d seconds (the first move after play: none), its values put; at the end of an animation that does
			-- not loop: stopped, the next queued one played, animation_finished sent
			on gdAnimMove p, d
			  global gdObjects
			  put gdObjects[p]["@from"] into a
			  if a is empty then exit gdAnimMove
			  put false into started
			  if gdObjects[p]["@start"] is true then
			    put 0 into d
			    put false into gdObjects[p]["@start"]
			    put true into started
			  end if
			  put gdObjects[a]["length"] into len
			  put gdObjects[a]["loop_mode"] into lm
			  put gdObjects[p]["current_animation_position"] into pos
			  put pos + d into np
			  put false into ended
			  put false into tell
			  if lm = 1 and len > 0 then
			    put np - gdFloor(np / len) * len into np
			  else if lm = 2 and len > 0 then
			    put np - gdFloor(np / (len * 2)) * len * 2 into np
			    if np > len then
			      put len * 2 - np into np
			    end if
			  else if d >= 0 and np >= len then
			    put len into np
			    put true into ended
			    put pos < len into tell
			  else if d < 0 and np <= 0 then
			    put 0 into np
			    put true into ended
			    put pos > 0 into tell
			  end if
			  put np into gdObjects[p]["current_animation_position"]
			  gdAnimApply p, a, np
			  if gdObjects[a]["@calls"] is true then
			    put a into played
			    gdAnimKeys p, played, pos, np, d, lm, len, started
			    -- (a method that freed the player, or played another animation on it: this one's end not told)
			    if gdObjects[p]["@class"] is empty or gdObjects[p]["@from"] is not played then exit gdAnimMove
			  end if
			  if not ended then exit gdAnimMove
			  put gdObjects[p]["assigned_animation"] into nm
			  put gdObjects[p]["@queue"] into q
			  if q is not empty then
			    put line 1 of q into nx
			    delete line 1 of q
			    put q into gdObjects[p]["@queue"]
			    gdAnimPlay p, nx
			    exit gdAnimMove
			  end if
			  put false into gdObjects[p]["@play"]
			  put empty into gdObjects[p]["current_animation"]
			  if tell then gdNEmit p, "animation_finished", nm
			end gdAnimMove""");
		h("""
			-- The animation's values at time t put into the nodes its tracks name (from the player's root node, its parent): a value
			-- between two keys made by their interpolation; one the player put there already not put again
			on gdAnimApply p, a, t
			  global gdObjects
			  put gdObjects[p]["root_node"] into rn
			  if rn is empty or rn is ".." then put gdObjects[p]["@parent"] into root
			  else put gdNFind(p, rn) into root
			  if root is empty then exit gdAnimApply
			  repeat with i = 0 to gdObjects[a]["@n"] - 1
			    put gdObjects[a]["path/" & i] into path
			    put offset(":", path) into c
			    if c is 0 then next repeat
			    put gdObjects[a]["kt/" & i] into ts
			    put the number of items of ts into n
			    if n is 0 then next repeat
			    put gdObjects[a]["tr/" & i] into trs
			    put n > 1 and gdObjects[a]["loop_mode"] is 1 and gdObjects[a]["wrap/" & i] is not false and gdObjects[a]["in/" & i] is not 0 into wraps
			    if wraps and (t < item 1 of ts or t > item n of ts) then
			      -- (a looping animation: from its last key round to its first, as Godot's loop_wrap)
			      put gdObjects[a]["length"] - item n of ts + item 1 of ts into span
			      if t > item n of ts then
			        put t - item n of ts into e
			      else
			        put t + gdObjects[a]["length"] - item n of ts into e
			      end if
			      put gdObjects[a]["v/" & i & "/" & n] into v
			      if span > 0 then
			        put e / span into f
			        put item n of trs into tr
			        if tr is not empty and tr is not 1 then put gdAnimEase(f, tr) into f
			        put gdTwLerp(v, gdObjects[a]["v/" & i & "/1"], f) into v
			      end if
			    else if n is 1 or t <= item 1 of ts then
			      put gdObjects[a]["v/" & i & "/1"] into v
			    else if t >= item n of ts then
			      put gdObjects[a]["v/" & i & "/" & n] into v
			    else
			      repeat with k = 2 to n
			        if item k of ts > t then exit repeat
			      end repeat
			      put gdObjects[a]["v/" & i & "/" & (k - 1)] into v
			      if gdObjects[a]["in/" & i] is not 0 then
			        put item k - 1 of ts into t0
			        put item k of ts into t1
			        if t1 > t0 then
			          -- (the key's transition: Godot's ease of the way between the keys)
			          put (t - t0) / (t1 - t0) into f
			          put item k - 1 of trs into tr
			          if tr is not empty and tr is not 1 then put gdAnimEase(f, tr) into f
			          put gdTwLerp(v, gdObjects[a]["v/" & i & "/" & k], f) into v
			        end if
			      end if
			    end if
			    if gdObjects[p]["@v/" & path] is v and gdObjects[p]["@vr/" & path] is root then next repeat
			    put v into gdObjects[p]["@v/" & path]
			    put root into gdObjects[p]["@vr/" & path]
			    put char 1 to c - 1 of path into np
			    if np is empty or np is "." then
			      put root into o
			    else
			      put gdObjects[p]["@n/" & np] into o
			      if o is empty or gdObjects[o]["@parent"] is empty or gdObjects[p]["@nr/" & np] is not root then
			        put gdNFind(root, np) into o
			        put o into gdObjects[p]["@n/" & np]
			        put root into gdObjects[p]["@nr/" & np]
			      end if
			    end if
			    if o is empty then next repeat
			    gdTwPut o, char c + 1 to length(path) of path, v
			  end repeat
			end gdAnimApply""");
		h("""
			-- The method and audio keys the player passed moving from t0 to t1 by d seconds: called and played as Godot does (at
			-- play(), the key at the start; a looping animation past its end: the keys to its end, then those from its start)
			on gdAnimKeys p, a, t0, t1, d, lm, len, started
			  if started then
			    gdAnimKeysIn p, a, t1, t1, true, true
			  else if d > 0 then
			    if lm = 1 and t1 < t0 then
			      gdAnimKeysIn p, a, t0, len, false, true
			      gdAnimKeysIn p, a, 0, t1, true, true
			    else
			      gdAnimKeysIn p, a, t0, t1, false, true
			    end if
			  else if d < 0 then
			    if lm = 1 and t1 > t0 then
			      gdAnimKeysIn p, a, 0, t0, true, false
			      gdAnimKeysIn p, a, t1, len, true, true
			    else
			      gdAnimKeysIn p, a, t1, t0, true, false
			    end if
			  end if
			end gdAnimKeys""");
		h("""
			-- The method and audio keys from lo to hi (each end in or not): a method track's method called on its node (gdAnimCall, the
			-- converter's), an audio track's sound played on its audio player
			on gdAnimKeysIn p, a, lo, hi, loIn, hiIn
			  global gdObjects
			  put gdObjects[p]["root_node"] into rn
			  if rn is empty or rn is ".." then put gdObjects[p]["@parent"] into root
			  else put gdNFind(p, rn) into root
			  if root is empty then exit gdAnimKeysIn
			  repeat with i = 0 to gdObjects[a]["@n"] - 1
			    put gdObjects[a]["kind/" & i] into tk
			    if tk is empty then next repeat
			    put 0 into k
			    put empty into o
			    repeat for each item t in gdObjects[a]["kt/" & i]
			      add 1 to k
			      if t < lo or t > hi then next repeat
			      if t = lo and loIn is false then next repeat
			      if t = hi and hiIn is false then next repeat
			      if o is empty then
			        put gdObjects[a]["path/" & i] into np
			        if np is empty or np is "." then put root into o
			        else put gdNFind(root, np) into o
			        if o is empty then exit repeat
			      end if
			      if tk is "method" then
			        put "a/" & i & "/" & k & "/" into ak
			        gdAnimCall o, gdObjects[a]["m/" & i & "/" & k], gdObjects[a][ak & 1], gdObjects[a][ak & 2], gdObjects[a][ak & 3], gdObjects[a][ak & 4]
			        if gdObjects[p]["@class"] is empty then
			          exit gdAnimKeysIn
			        end if
			      else
			        gdNSet o, "stream", gdObjects[a]["v/" & i & "/" & k]
			        gdAudioPlay o
			      end if
			    end repeat
			  end repeat
			end gdAnimKeysIn""");
		h("""
			-- Godot's ease(x, curve): 1 straight, above 1 slow then fast, 0-1 fast then slow, below 0 slow at both ends, 0 none
			function gdAnimEase x, c
			  if x < 0 then put 0 into x
			  if x > 1 then put 1 into x
			  if c > 0 then
			    if c < 1 then return 1 - (1 - x) ^ (1 / c)
			    return x ^ c
			  end if
			  if c < 0 then
			    if x < 0.5 then return ((x * 2) ^ (0 - c)) * 0.5
			    return (1 - (1 - (x - 0.5) * 2) ^ (0 - c)) * 0.5 + 0.5
			  end if
			  return 0
			end gdAnimEase""");
		// ---- files the game writes (user://…): their text in the save data, a savedValue named by the path (§12)
		h("""
			function gdFileOpenW p
			  global gdFileBuf
			  put empty into gdFileBuf[p]
			  return p
			end gdFileOpenW""");
		h("""
			on gdFileStore f, s
			  global gdFileBuf
			  put s after gdFileBuf[f]
			end gdFileStore""");
		h("""
			function gdFileStored f, s
			  gdFileStore f, s
			  return true
			end gdFileStored""");
		h("""
			-- A file written flushed or closed: its text the savedValue of its path
			on gdFileFlush f
			  global gdFileBuf
			  if (return & the keys of gdFileBuf & return) contains (return & f & return) then set the savedValue of f to gdFileBuf[f]
			end gdFileFlush""");
		h("""
			function gdFileRemove p
			  set the savedValue of p to empty
			  return 0
			end gdFileRemove""");
		h("""
			function gdFileRename a, b
			  set the savedValue of b to the savedValue of a
			  set the savedValue of a to empty
			  return 0
			end gdFileRename""");
		// ---- Godot's values as JSON (JSON.stringify): dictionaries, lists, numbers, true/false, texts
		h("""
			function gdJsonText v
			  global gdObjects
			  if v is an array then
			    put "[" into r
			    repeat with i = 0 to the number of elements of v - 1
			      if i > 0 then put "," after r
			      put gdJsonText(v[i]) after r
			    end repeat
			    return r & "]"
			  end if
			  if char 1 of v is "@" and gdObjects[v]["@class"] is "Dict" then
			    put gdObjects[v] into d
			    put "{" into r
			    repeat for each key k in d
			      if k is "@class" then next repeat
			      if r is not "{" then put "," after r
			      put gdJsonStr(k) & ":" & gdJsonText(d[k]) after r
			    end repeat
			    return r & "}"
			  end if
			  if v is "true" or v is "false" then return v
			  if v is a number and v is not empty then return v
			  return gdJsonStr(v)
			end gdJsonText""");
		h("""
			function gdJsonStr s
			  replace "\\" with "\\\\" in s
			  replace quote with "\\" & quote in s
			  replace linefeed with "\\n" in s
			  replace numToChar(13) with "\\r" in s
			  replace tab with "\\t" in s
			  return quote & s & quote
			end gdJsonStr""");
		// ---- the project's data files: JSON made Godot's values (objects: dictionaries in gdObjects, lists: arrays from 0)
		h("""
			function gdJsonParse t
			  global gdJsonT, gdJsonI, gdJsonN
			  put t into gdJsonT
			  put 1 into gdJsonI
			  put length(t) into gdJsonN
			  if gdJsonN is 0 then return empty
			  return gdJsonValue()
			end gdJsonParse""");
		h("""
			on gdJsonSkip
			  global gdJsonT, gdJsonI, gdJsonN
			  repeat while gdJsonI <= gdJsonN
			    put char gdJsonI of gdJsonT into c
			    if c is not space and c is not tab and c is not return and c is not linefeed and c is not numToChar(13) then exit repeat
			    add 1 to gdJsonI
			  end repeat
			end gdJsonSkip""");
		h("""
			function gdJsonValue
			  global gdJsonT, gdJsonI, gdJsonN, gdObjects
			  gdJsonSkip
			  put char gdJsonI of gdJsonT into c
			  if c is "{" then
			    add 1 to gdJsonI
			    put gdDict() into d
			    gdJsonSkip
			    if char gdJsonI of gdJsonT is "}" then
			      add 1 to gdJsonI
			      return d
			    end if
			    repeat while gdJsonI <= gdJsonN
			      gdJsonSkip
			      put gdJsonValue() into k
			      gdJsonSkip
			      add 1 to gdJsonI
			      put gdJsonValue() into gdObjects[d][k]
			      gdJsonSkip
			      put char gdJsonI of gdJsonT into c
			      add 1 to gdJsonI
			      if c is not "," then exit repeat
			    end repeat
			    return d
			  end if
			  if c is "[" then
			    add 1 to gdJsonI
			    put empty into a
			    put 0 into n
			    gdJsonSkip
			    if char gdJsonI of gdJsonT is "]" then
			      add 1 to gdJsonI
			      return a
			    end if
			    repeat while gdJsonI <= gdJsonN
			      put gdJsonValue() into a[n]
			      add 1 to n
			      gdJsonSkip
			      put char gdJsonI of gdJsonT into c
			      add 1 to gdJsonI
			      if c is not "," then exit repeat
			    end repeat
			    return a
			  end if
			  if c is quote then
			    add 1 to gdJsonI
			    put empty into r
			    repeat while gdJsonI <= gdJsonN
			      put offset(quote, char gdJsonI to gdJsonN of gdJsonT) into q
			      put offset("\\", char gdJsonI to gdJsonN of gdJsonT) into b
			      if b is 0 or b > q then
			        put char gdJsonI to gdJsonI + q - 2 of gdJsonT after r
			        add q to gdJsonI
			        return r
			      end if
			      put char gdJsonI to gdJsonI + b - 2 of gdJsonT after r
			      add b to gdJsonI
			      put char gdJsonI of gdJsonT into e
			      add 1 to gdJsonI
			      if e is "n" then put return after r
			      else if e is "t" then put tab after r
			      else if e is "r" then put numToChar(13) after r
			      else if e is "u" then
			        put numToCodepoint(baseConvert(char gdJsonI to gdJsonI + 3 of gdJsonT, 16, 10)) after r
			        add 4 to gdJsonI
			      else put e after r
			    end repeat
			    return r
			  end if
			  if c is "t" then
			    add 4 to gdJsonI
			    return true
			  end if
			  if c is "f" then
			    add 5 to gdJsonI
			    return false
			  end if
			  if c is "n" then
			    add 4 to gdJsonI
			    return empty
			  end if
			  put gdJsonI into s
			  repeat while gdJsonI <= gdJsonN and "-+.eE0123456789" contains char gdJsonI of gdJsonT
			    add 1 to gdJsonI
			  end repeat
			  if gdJsonI is s then
			    add 1 to gdJsonI
			    return empty
			  end if
			  put char s to gdJsonI - 1 of gdJsonT into v
			  return v + 0
			end gdJsonValue""");
		// ---- the pointer
		h("""
			-- The control under a point that takes the mouse (from the top): empty when none
			function gdUiHit p
			  global gdObjects, gdUiOrder
			  put item 1 of p into px
			  put item 2 of p into py
			  repeat with i = the number of lines of gdUiOrder down to 1
			    put line i of gdUiOrder into k
			    put gdObjects[k]["@class"] into c
			    if c is empty or c contains "2D" or c is "Node" or c is "Timer" or c is "AnimationPlayer" or c is "CanvasLayer" then next repeat
			    if gdObjects[k]["mouse_filter"] is 2 or gdObjects[k]["@gv"] is not true or gdObjects[k]["@gcut"] is true then next repeat
			    put gdObjects[k]["@g"] into g
			    if px >= item 1 of g and py >= item 2 of g and px < item 1 of g + item 3 of g and py < item 2 of g + item 4 of g then return k
			  end repeat
			  return empty
			end gdUiHit""");
		h("""
			-- The card's mouseDown and mouseUp: the button under it pressed (button_down, button_up, pressed)
			on gdUiMouse down
			  global gdObjects, gdUiDown, gdUiHot, gdParts
			  if down then put gdUiHit(the clickLoc) into b
			  else put gdUiHit(the mouseLoc) into b
			  if b is not empty and not (gdObjects[b]["@class"] contains "Button" or gdObjects[b]["@class"] is "CheckBox") then put empty into b
			  if down then
			    put b into gdUiDown
			    if b is not empty and gdObjects[b]["disabled"] is not true then
			      gdNTouch b
			      gdNEmit b, "button_down"
			    end if
			    exit gdUiMouse
			  end if
			  put gdUiDown into d
			  put empty into gdUiDown
			  if d is not empty and gdObjects[d]["@class"] is not empty then
			    gdNTouch d
			    if gdObjects[d]["disabled"] is not true then
			      gdNEmit d, "button_up"
			      if d is b and gdObjects[d]["@class"] is not empty then
			        if gdObjects[d]["toggle_mode"] is true then
			          put not (gdObjects[d]["button_pressed"] is true) into gdObjects[d]["button_pressed"]
			          gdNEmit d, "toggled", gdObjects[d]["button_pressed"]
			        end if
			        gdNEmit d, "pressed"
			      end if
			    end if
			  end if
			  -- (a button of the scene whose pressed a script connected)
			  if b is empty and word 2 of the target is "button" and gdParts is an array then
			    put "button " & the id of the target into p
			    repeat for each line k in the keys of gdParts
			      if gdParts[k] is p then gdNEmit k, "pressed"
			    end repeat
			  end if
			end gdUiMouse""");
		h("""
			on gdUiHover
			  global gdObjects, gdUiHot, gdUiLastLoc
			  put the mouseLoc into p
			  if p is gdUiLastLoc and (gdUiHot is empty or gdObjects[gdUiHot]["@class"] is not empty) then exit gdUiHover
			  put p into gdUiLastLoc
			  put gdUiHit(p) into b
			  if b is gdUiHot then exit gdUiHover
			  put gdUiHot into old
			  put b into gdUiHot
			  if old is not empty and gdObjects[old]["@class"] is not empty then
			    gdNTouch old
			    gdNEmit old, "mouse_exited"
			  end if
			  if b is not empty and gdObjects[b]["@class"] is not empty then
			    gdNTouch b
			    gdNEmit b, "mouse_entered"
			  end if
			end gdUiHover""");
		h("""
			on gdNFocus n
			  global gdUiFocus, gdObjects
			  put gdUiFocus into old
			  put n into gdUiFocus
			  if old is not n then
			    if old is not empty and gdObjects[old]["@class"] is not empty then gdNTouch old
			    if n is not empty then gdNTouch n
			  end if
			  if old is not empty and old is not n and gdObjects[old]["@class"] is not empty then gdNEmit old, "focus_exited"
			  if n is not empty and old is not n then gdNEmit n, "focus_entered"
			  if n is not empty then gdUiFollow n
			end gdNFocus""");
	}
}

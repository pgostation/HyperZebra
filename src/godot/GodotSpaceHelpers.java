/**
 * The handlers of HyperZebraTalk for a game's 3D (GODOT-NODES-SPEC-ja.md §13): Vector3, Basis and Transform3D worked out, and the
 * 3D nodes a game's scripts make, shown as spawned model3Ds, camera3Ds, light3Ds and emitter3Ds of the card's 3D space at the end
 * of a step. Registered into {@link GodotLogicHelpers} (a stack gets only the ones its code uses).
 */
final class GodotSpaceHelpers {
	private GodotSpaceHelpers() {}

	private static void h(String text) { GodotLogicHelpers.add(text); }

	static void register() {
		vectors();
		nodes();
		meshes();
		bodies();
	}

	/** The 3D nodes: values in gdObjects as the 2D ones (§7.1), each shown as a spawned 3D object of the card's 3D space (§13.2) */
	private static void nodes() {
		h("""
			-- What a 3D class is shown as: node (an empty model3D), mesh, camera, light, env, label, sprite, particles, multimesh,
			-- shape (a body's collider), or empty (a resource: a mesh, a material…)
			function gd3Kind c
			  if c is "MeshInstance3D" then return "mesh"
			  if c is "Camera3D" then return "camera"
			  if c is "DirectionalLight3D" or c is "OmniLight3D" or c is "SpotLight3D" then return "light"
			  if c is "WorldEnvironment" then return "env"
			  if c is "Label3D" then return "label"
			  if c is "Sprite3D" or c is "AnimatedSprite3D" then return "sprite"
			  if c is "CPUParticles3D" or c is "GPUParticles3D" then return "particles"
			  if c is "MultiMeshInstance3D" then return "multimesh"
			  if c is "CollisionShape3D" then return "shape"
			  if char length(c) - 1 to length(c) of c is not "3D" then return empty
			  if c contains "Shape" or c contains "Material" or c contains "Mesh" or c contains "Texture" or c is "Curve3D" then return empty
			  return "node"
			end gd3Kind""");
		h("""
			-- Whether a class is one of Godot's 3D ones (a node or a resource) made here
			function gd3Class c
			  if char length(c) - 1 to length(c) of c is "3D" or c is "WorldEnvironment" then return true
			  return c is among the items of "BoxMesh,SphereMesh,CylinderMesh,CapsuleMesh,PrismMesh,TorusMesh,PlaneMesh,QuadMesh,ArrayMesh,SurfaceTool,MultiMesh,Environment,Sky,ProceduralSkyMaterial,PhysicalSkyMaterial"
			end gd3Class""");
		h("""
			-- A 3D class's first values (Godot's): position, rotation (radians), scale; a mesh's, a material's, a light's…
			on gd3Init o, c
			  global gdObjects, gd3Areas
			  put true into gdObjects[o]["@3d"]
			  put "0,0,0" into gdObjects[o]["position"]
			  put "0,0,0" into gdObjects[o]["rotation"]
			  put "1,1,1" into gdObjects[o]["scale"]
			  put true into gdObjects[o]["visible"]
			  if c is "BoxMesh" or c is "PrismMesh" or c is "BoxShape3D" then put "1,1,1" into gdObjects[o]["size"]
			  if c is "PrismMesh" then put 0.5 into gdObjects[o]["left_to_right"]
			  if c is "SphereMesh" then
			    put 0.5 into gdObjects[o]["radius"]
			    put 1 into gdObjects[o]["height"]
			    put 64 into gdObjects[o]["radial_segments"]
			    put 32 into gdObjects[o]["rings"]
			  end if
			  if c is "CylinderMesh" then
			    put 0.5 into gdObjects[o]["top_radius"]
			    put 0.5 into gdObjects[o]["bottom_radius"]
			    put 2 into gdObjects[o]["height"]
			    put 64 into gdObjects[o]["radial_segments"]
			  end if
			  if c is "CapsuleMesh" or c is "CapsuleShape3D" or c is "CylinderShape3D" then
			    put 0.5 into gdObjects[o]["radius"]
			    put 2 into gdObjects[o]["height"]
			    put 64 into gdObjects[o]["radial_segments"]
			  end if
			  if c is "SphereShape3D" then put 0.5 into gdObjects[o]["radius"]
			  if c is "TorusMesh" then
			    put 0.5 into gdObjects[o]["inner_radius"]
			    put 1 into gdObjects[o]["outer_radius"]
			    put 64 into gdObjects[o]["rings"]
			    put 32 into gdObjects[o]["ring_segments"]
			  end if
			  if c is "PlaneMesh" then
			    put "2,2" into gdObjects[o]["size"]
			    put 1 into gdObjects[o]["orientation"]
			  end if
			  if c is "QuadMesh" then
			    put "1,1" into gdObjects[o]["size"]
			    put 2 into gdObjects[o]["orientation"]
			  end if
			  if c contains "Material" then
			    put "1,1,1,1" into gdObjects[o]["albedo_color"]
			    put 0 into gdObjects[o]["metallic"]
			    put 1 into gdObjects[o]["roughness"]
			    put "0,0,0,1" into gdObjects[o]["emission"]
			    put false into gdObjects[o]["emission_enabled"]
			    put 1 into gdObjects[o]["shading_mode"]
			    put 0 into gdObjects[o]["transparency"]
			    put 0 into gdObjects[o]["cull_mode"]
			  end if
			  if c is "Camera3D" then
			    put 75 into gdObjects[o]["fov"]
			    put 0.05 into gdObjects[o]["near"]
			    put 4000 into gdObjects[o]["far"]
			    put false into gdObjects[o]["current"]
			    put 0 into gdObjects[o]["projection"]
			    put 1 into gdObjects[o]["size"]
			  end if
			  if c contains "Light3D" then
			    put "1,1,1,1" into gdObjects[o]["light_color"]
			    put 1 into gdObjects[o]["light_energy"]
			    put false into gdObjects[o]["shadow_enabled"]
			  end if
			  if c is "OmniLight3D" then put 5 into gdObjects[o]["omni_range"]
			  if c is "SpotLight3D" then
			    put 5 into gdObjects[o]["spot_range"]
			    put 45 into gdObjects[o]["spot_angle"]
			  end if
			  if c is "Environment" then
			    put 0 into gdObjects[o]["background_mode"]
			    put "0,0,0,1" into gdObjects[o]["background_color"]
			    put "0,0,0,1" into gdObjects[o]["ambient_light_color"]
			    put 1 into gdObjects[o]["ambient_light_energy"]
			    put 0 into gdObjects[o]["ambient_light_source"]
			    put false into gdObjects[o]["fog_enabled"]
			    put "0.518,0.553,0.608,1" into gdObjects[o]["fog_light_color"]
			    put 0.01 into gdObjects[o]["fog_density"]
			  end if
			  if c is "ProceduralSkyMaterial" then
			    put "0.385,0.454,0.55,1" into gdObjects[o]["sky_top_color"]
			    put "0.646,0.656,0.671,1" into gdObjects[o]["sky_horizon_color"]
			  end if
			  if c is "Label3D" then
			    put empty into gdObjects[o]["text"]
			    put 32 into gdObjects[o]["font_size"]
			    put 0.005 into gdObjects[o]["pixel_size"]
			    put "1,1,1,1" into gdObjects[o]["modulate"]
			    put "0,0,0,1" into gdObjects[o]["outline_modulate"]
			    put 12 into gdObjects[o]["outline_size"]
			    put 0 into gdObjects[o]["billboard"]
			  end if
			  if c is "Sprite3D" or c is "AnimatedSprite3D" then
			    put 0.01 into gdObjects[o]["pixel_size"]
			    put 0 into gdObjects[o]["billboard"]
			    put "1,1,1,1" into gdObjects[o]["modulate"]
			  end if
			  if c is "CPUParticles3D" or c is "GPUParticles3D" then
			    put true into gdObjects[o]["emitting"]
			    put 8 into gdObjects[o]["amount"]
			    put 1 into gdObjects[o]["lifetime"]
			    put false into gdObjects[o]["one_shot"]
			    put 0 into gdObjects[o]["explosiveness"]
			    put "1,0,0" into gdObjects[o]["direction"]
			    put 45 into gdObjects[o]["spread"]
			    put "0,-9.8,0" into gdObjects[o]["gravity"]
			    put 0 into gdObjects[o]["initial_velocity_min"]
			    put 0 into gdObjects[o]["initial_velocity_max"]
			    put 1 into gdObjects[o]["scale_amount_min"]
			    put 1 into gdObjects[o]["scale_amount_max"]
			    put "1,1,1,1" into gdObjects[o]["color"]
			    put 0 into gdObjects[o]["emission_shape"]
			    put 1 into gdObjects[o]["emission_sphere_radius"]
			    put "1,1,1" into gdObjects[o]["emission_box_extents"]
			  end if
			  if c is "MultiMesh" then
			    put 0 into gdObjects[o]["instance_count"]
			    put 1 into gdObjects[o]["transform_format"]
			  end if
			  if c contains "Body3D" then
			    put "0,0,0" into gdObjects[o]["velocity"]
			    put "0,1,0" into gdObjects[o]["up_direction"]
			    put 0.785398 into gdObjects[o]["floor_max_angle"]
			    put 1 into gdObjects[o]["collision_layer"]
			    put 1 into gdObjects[o]["collision_mask"]
			  end if
			  if c is "Area3D" then
			    put true into gdObjects[o]["monitoring"]
			    put true into gdObjects[o]["monitorable"]
			    put 1 into gdObjects[o]["collision_layer"]
			    put 1 into gdObjects[o]["collision_mask"]
			    put o & return after gd3Areas
			  end if
			  if c is "PathFollow3D" then
			    put 0 into gdObjects[o]["progress"]
			    put 0 into gdObjects[o]["progress_ratio"]
			    put 3 into gdObjects[o]["rotation_mode"]
			    put true into gdObjects[o]["loop"]
			    put 0 into gdObjects[o]["h_offset"]
			    put 0 into gdObjects[o]["v_offset"]
			  end if
			end gd3Init""");
		h("""
			-- A 3D node's or resource's property set (gdNSet): kept, the node shown again at the end of the step
			on gd3Set n, p, v
			  global gdObjects
			  if p is "rotation_degrees" then
			    put "rotation" into p
			    put gd3Rad(v) into v
			  end if
			  -- (a PathFollow3D's place along its path: put on the curve)
			  if gdObjects[n]["@class"] is "PathFollow3D" and p is among the items of "progress,progress_ratio,h_offset,v_offset,loop,rotation_mode,use_model_front" then
			    put v into gdObjects[n][p]
			    if p is "progress_ratio" then put true into gdObjects[n]["@byRatio"]
			    else if p is "progress" then put false into gdObjects[n]["@byRatio"]
			    gd3PathPlace n
			    exit gd3Set
			  end if
			  if p is "global_position" or p is "global_transform" or p is "global_rotation" or p is "global_basis" then
			    gd3SetGlobal n, p, v
			    exit gd3Set
			  end if
			  if p is "transform" then
			    put item 10 to 12 of v into gdObjects[n]["position"]
			    put gdBasEuler(item 1 to 9 of v) into gdObjects[n]["rotation"]
			    put gdBasScale(item 1 to 9 of v) into gdObjects[n]["scale"]
			  else if p is "basis" then
			    put gdBasEuler(v) into gdObjects[n]["rotation"]
			    put gdBasScale(v) into gdObjects[n]["scale"]
			  else
			    put v into gdObjects[n][p]
			  end if
			  -- (a resource a node uses: its users shown again; a resource given to a node: the node one of its users)
			  if gd3Kind(gdObjects[n]["@class"]) is empty then
			    add 1 to gdObjects[n]["@rev"]
			    repeat for each line u in gdObjects[n]["@users"]
			      if char 1 of v is "@" then gd3Use v, u
			      gd3Touch u
			    end repeat
			    exit gd3Set
			  end if
			  if char 1 of v is "@" and (p is "mesh" or p is "material_override" or p is "environment" or p is "multimesh" or p is "shape" or p is "material_overlay") then gd3Use v, n
			  gd3Touch n
			  -- (a body's layers: its shapes' groups)
			  if p is "collision_layer" or p is "collision_mask" then
			    repeat for each line c in gdObjects[n]["@kids"]
			      if gdObjects[c]["@class"] is "CollisionShape3D" then gd3Touch c
			    end repeat
			  end if
			end gd3Set""");
		h("""
			-- n uses the resource r (a mesh, a material, an environment…): its changes show n again
			on gd3Use r, n
			  global gdObjects
			  if r is empty or char 1 of r is not "@" then exit gd3Use
			  if (return & gdObjects[r]["@users"]) contains (return & n & return) then exit gd3Use
			  put n & return after gdObjects[r]["@users"]
			  -- (a mesh's surfaces' materials too)
			  repeat for each line m in gdObjects[r]["@mats"]
			    gd3Use m, n
			  end repeat
			  if gdObjects[r]["material"] is not empty then gd3Use gdObjects[r]["material"], n
			  if gdObjects[r]["sky"] is not empty then gd3Use gdObjects[r]["sky"], n
			  if gdObjects[r]["sky_material"] is not empty then gd3Use gdObjects[r]["sky_material"], n
			  if gdObjects[r]["mesh"] is not empty then gd3Use gdObjects[r]["mesh"], n
			end gd3Use""");
		h("""
			on gd3Touch n
			  global gd3Dirty
			  put n & return after gd3Dirty
			end gd3Touch""");
		h("""
			-- A 3D node's property (gdNGet): global ones from the card's 3D space
			function gd3Get n, p
			  global gdObjects
			  if p is "rotation_degrees" then return gd3Deg(gdObjects[n]["rotation"])
			  if p is "transform" then return gdBasMake(gdObjects[n]["rotation"], gdObjects[n]["scale"]) & "," & gdObjects[n]["position"]
			  if p is "basis" then return gdBasMake(gdObjects[n]["rotation"], gdObjects[n]["scale"])
			  if p is "global_position" or p is "global_transform" or p is "global_rotation" or p is "global_basis" or p is "global_rotation_degrees" then return gd3Global(n, p)
			  if p is "quaternion" then return gdBasQuat(gdBasMake(gdObjects[n]["rotation"], "1,1,1"))
			  return gdObjects[n][p]
			end gd3Get""");
		h("""
			-- A node's place and turn in the world: its 3D object's, made and placed now (a node not shown: its own)
			function gd3Global n, p
			  global gdObjects
			  put gd3Flush(n) into ni
			  if ni is empty then
			    put gdObjects[n]["position"] into w
			    put gdObjects[n]["rotation"] into r
			  else
			    put the worldPosition of node3D id ni into w
			    put gd3Rad(the worldRotation of node3D id ni) into r
			  end if
			  if p is "global_position" then return w
			  if p is "global_rotation" then return r
			  if p is "global_rotation_degrees" then return gd3Deg(r)
			  put gdBasMake(r, gdObjects[n]["scale"]) into b
			  if p is "global_basis" then return b
			  return b & "," & w
			end gd3Global""");
		h("""
			on gd3SetGlobal n, p, v
			  global gdObjects
			  put gd3Flush(n) into ni
			  if p is "global_transform" then
			    put gdBasScale(item 1 to 9 of v) into gdObjects[n]["scale"]
			    put gdBasEuler(item 1 to 9 of v) into r
			    put item 10 to 12 of v into w
			  else if p is "global_basis" then
			    put gdBasScale(v) into gdObjects[n]["scale"]
			    put gdBasEuler(v) into r
			    put empty into w
			  else if p is "global_rotation" then
			    put v into r
			    put empty into w
			  else
			    put empty into r
			    put v into w
			  end if
			  if ni is empty then
			    if w is not empty then put w into gdObjects[n]["position"]
			    if r is not empty then
			      put r into gdObjects[n]["rotation"]
			    end if
			  else
			    -- (the 3D space works out the place in the parent)
			    if w is not empty then
			      set the worldPosition of node3D id ni to w
			      put the position of node3D id ni into gdObjects[n]["position"]
			      put gdObjects[n]["position"] into gdObjects[n]["@w:position"]
			    end if
			    if r is not empty then
			      set the worldRotation of node3D id ni to gd3Deg(r)
			      put the rotation of node3D id ni into gdObjects[n]["@w:rotation"]
			      put gd3Rad(gdObjects[n]["@w:rotation"]) into gdObjects[n]["rotation"]
			    end if
			  end if
			  gd3Touch n
			end gd3SetGlobal""");
		h("""
			-- reparent() of a 3D node: its place, turn and size in the world kept (keep_global_transform)
			on gd3Reparent n, p, keep
			  global gdObjects
			  if keep is not false then put gd3Global(n, "global_transform") into g
			  put gdObjects[n]["@parent"] into was
			  if was is not empty then gdNRemoveChild was, n
			  gdNAddChild p, n
			  if keep is false then exit gd3Reparent
			  put gdBasScale(item 1 to 9 of g) into sw
			  put gdBasScale(item 1 to 9 of gd3Global(p, "global_transform")) into sp
			  gd3SetGlobal n, "global_transform", g
			  repeat with i = 1 to 3
			    if item i of sp is not 0 then put (item i of sw) / (item i of sp) into item i of sw
			  end repeat
			  put sw into gdObjects[n]["scale"]
			  gd3Touch n
			end gd3Reparent""");
		h("""
			-- A node shown now with its values, its parents first (to read where it is in the world): its 3D object's id
			function gd3Flush n
			  global gdObjects
			  put empty into up
			  put n into k
			  repeat 64 times
			    if k is empty or char 1 of k is not "@" then exit repeat
			    if gdObjects[k]["@3d"] is true then put k & return before up
			    put gdObjects[k]["@parent"] into k
			  end repeat
			  repeat for each line k in up
			    gd3Apply k
			  end repeat
			  return gdObjects[n]["@3id"]
			end gd3Flush""");
		h("""
			on gd3Sync
			  global gd3Dirty, gdObjects, gd3Boards
			  if gd3Dirty is not empty then
			    put gd3Dirty into d
			    put empty into gd3Dirty
			    put empty into seen
			    repeat for each line n in d
			      if n is empty then next repeat
			      if seen[n] is true then next repeat
			      put true into seen[n]
			      if gdObjects[n]["@class"] is not empty then gd3Apply n
			    end repeat
			  end if
			  if gd3Boards is not empty then gd3BoardsFollow
			end gd3Sync""");
		h("""
			-- The 3D object of a node in the tree, made now (in its parent's): its id; empty when it is not shown (not in the tree, in a
			-- SubViewport, a resource, a body's shape)
			function gd3Make n
			  global gdObjects, gd3Made, gd3Boards, gd3Of, gd3Count, gd3Full
			  if gdObjects[n]["@3id"] is not empty then return gdObjects[n]["@3id"]
			  put gd3Kind(gdObjects[n]["@class"]) into k
			  if k is empty then return empty
			  -- (no more than the stack's spawnLimit, less room for the parts the game shows: the others are not shown, said once)
			  if gd3Count + 500 >= the spawnLimit of this stack then
			    if gd3Full is not true then gdFailed "3D", "more 3D objects than the stack's spawnLimit (" & the spawnLimit of this stack & ") leaves room for: the others are not shown"
			    put true into gd3Full
			    return empty
			  end if
			  -- (a shape: a collider when it is a body's, §13.4)
			  if k is "shape" and not (gdObjects[gdObjects[n]["@parent"]]["@class"] contains "Body3D") then return empty
			  -- (the 3D node it is in; a node in a SubViewport is not shown on the card)
			  put gdObjects[n]["@parent"] into p
			  put empty into pid
			  repeat 64 times
			    if p is empty then return empty
			    if char 1 of p is not "@" then exit repeat
			    if gdObjects[p]["@class"] is empty then return empty
			    if gdObjects[p]["@class"] is "SubViewport" then return empty
			    if gdObjects[p]["@3d"] is true then
			      put gd3Make(p) into pid
			      if pid is empty then return empty
			      exit repeat
			    end if
			    put gdObjects[p]["@parent"] into p
			  end repeat
			  -- (a camera named: the card's camera is one by its name)
			  put "gd" & char 2 to length(n) of n into nm
			  -- (a model file a scene instances: the stack's model of it, §9.6.1)
			  put empty into ast
			  if gdObjects[n]["@model"] is not empty then put gd3Asset(gdObjects[n]["@model"]) into ast
			  if ast is not empty and pid is empty then spawn model3D from asset ast
			  else if ast is not empty then spawn model3D from asset ast on node3D id pid
			  else if k is "camera" and pid is empty then spawn camera3D nm
			  else if k is "camera" then spawn camera3D nm on node3D id pid
			  else if k is "light" and pid is empty then spawn light3D
			  else if k is "light" then spawn light3D on node3D id pid
			  else if pid is empty then spawn model3D from mesh
			  else spawn model3D from mesh on node3D id pid
			  put last word of it into ni
			  put ni into gdObjects[n]["@3id"]
			  put n into gd3Of[ni]
			  gd3Followed n, ni
			  put gd3Count + 1 into gd3Count
			  put n & return after gd3Made
			  -- (what it showed before: nothing)
			  repeat for each item w in "position,rotation,scale,visible,mesh,mat,look,cam,env,board,emit,shape"
			    put "-" into gdObjects[n]["@w:" & w]
			  end repeat
			  put gdObjects[n]["@class"] into c
			  if c is "OmniLight3D" then set the lightType of node3D id ni to point
			  else if c is "SpotLight3D" then set the lightType of node3D id ni to spot
			  else if k is "light" then set the lightType of node3D id ni to directional
			  if k is "label" or k is "sprite" then put n & return after gd3Boards
			  return ni
			end gd3Make""");
		h("""
			-- The card's camera as the import made it: kept as the card opens (the game's camera is shown while it plays), given back as it closes
			on gd3CamKeep
			  global gd3CamWas
			  put the camera of this card into gd3CamWas
			end gd3CamKeep""");
		h("""
			on gd3CamBack
			  global gd3CamWas
			  if the camera of this card is not gd3CamWas then set the camera of this card to gd3CamWas
			end gd3CamBack""");
		// (FOLLOW-CAMERA-3D-SPEC-ja.md §8: a SpringArm3D's camera is a camera3D of the import that follows; the scripts turn the arm)
		h("""
			-- A SpringArm3D the scripts know, its camera the import's camera3D id ni that follows: the arm's turn, spring_length and
			-- collision_mask are the camera's followYaw and followPitch, followDistance and followAvoid (pk: the node it is on; also:
			-- the other names the scripts know it by, the members that hold it)
			on gd3Arm k, ni, pk, rot, len, mask, also
			  global gdObjects, gdNodes
			  if there is not a node3D id ni then exit gd3Arm
			  put gdUiNew("SpringArm3D") into o
			  put true into gdObjects[o]["@arm"]
			  put k into gdObjects[o]["@key"]
			  put pk into gdObjects[o]["@pkey"]
			  put ni into gdObjects[o]["@3id"]
			  put rot into gdObjects[o]["rotation"]
			  put len into gdObjects[o]["spring_length"]
			  put mask into gdObjects[o]["collision_mask"]
			  put 0.01 into gdObjects[o]["margin"]
			  put the followYaw of node3D id ni into gdObjects[o]["@w:yaw"]
			  put the followPitch of node3D id ni into gdObjects[o]["@w:pitch"]
			  put len into gdObjects[o]["@w:len"]
			  put mask is not 0 into gdObjects[o]["@w:avoid"]
			  put o into gdNodes[k]
			  repeat for each item a in also
			    if a is not empty then put o into gdNodes[a]
			  end repeat
			end gd3Arm""");
		h("""
			on gd3ArmApply n
			  global gdObjects, gdNodes
			  put gdObjects[n]["@3id"] into ni
			  if ni is empty then exit gd3ArmApply
			  if there is not a node3D id ni then exit gd3ArmApply
			  -- (round: the arm's turn and the turns of the game's nodes it is on; up: the arm's)
			  put gdObjects[n]["rotation"] into r
			  put (item 2 of r) * 180 / pi into y
			  put gdObjects[n]["@parent"] into p
			  if p is empty then put gdNodes[gdObjects[n]["@pkey"]] into p
			  repeat 32 times
			    if p is empty or char 1 of p is not "@" then exit repeat
			    if gdObjects[p]["@3d"] is not true then exit repeat
			    add (item 2 of gdObjects[p]["rotation"]) * 180 / pi to y
			    put gdObjects[p]["@parent"] into p
			  end repeat
			  put round(y * 10000) / 10000 into y
			  put round(max(-90, min(90, -(item 1 of r) * 180 / pi)) * 10000) / 10000 into pt
			  if y is not gdObjects[n]["@w:yaw"] then
			    set the followYaw of node3D id ni to y
			    put y into gdObjects[n]["@w:yaw"]
			  end if
			  if pt is not gdObjects[n]["@w:pitch"] then
			    set the followPitch of node3D id ni to pt
			    put pt into gdObjects[n]["@w:pitch"]
			  end if
			  put max(0, gdObjects[n]["spring_length"]) into d
			  if d is not gdObjects[n]["@w:len"] then
			    set the followDistance of node3D id ni to d
			    put d into gdObjects[n]["@w:len"]
			  end if
			  put gdObjects[n]["collision_mask"] is not 0 into a
			  if a is not gdObjects[n]["@w:avoid"] then
			    set the followAvoid of node3D id ni to a
			    put a into gdObjects[n]["@w:avoid"]
			  end if
			end gd3ArmApply""");
		h("""
			-- The import's camera3D id ni follows the game's node k: the 3D object made of it (named so that it can be followed)
			on gd3FollowOn k, ni
			  global gd3Follows, gdNodes, gdObjects
			  if not ((return & gd3Follows[k]) contains (return & ni & return)) then put ni & return after gd3Follows[k]
			  -- (made already: followed now)
			  put gdNodes[k] into n
			  if n is not empty then
			    if gdObjects[n]["@3id"] is not empty then gd3Followed n, gdObjects[n]["@3id"]
			  end if
			end gd3FollowOn""");
		h("""
			on gd3Followed n, ni
			  global gd3Follows, gdObjects
			  put gdObjects[n]["@key"] into k
			  if k is empty then exit gd3Followed
			  if gd3Follows[k] is empty then exit gd3Followed
			  set the name of node3D id ni to "gdFollowed" & ni
			  repeat for each line c in gd3Follows[k]
			    if c is not empty and there is a node3D id c then set the followTarget of node3D id c to "gdFollowed" & ni
			  end repeat
			end gd3Followed""");
		h("""
			-- A node shown with its values: what changed set on its 3D object (made now if it has none; its children too then)
			on gd3Apply n
			  global gdObjects
			  if gdObjects[n]["@class"] is "SpringArm3D" and gdObjects[n]["@arm"] is true then
			    gd3ArmApply n
			    exit gd3Apply
			  end if
			  put gdObjects[n]["@3id"] into ni
			  put ni is empty into fresh
			  if fresh then
			    if not gdNInTree(n) then exit gd3Apply
			    put gd3Make(n) into ni
			    if ni is empty then exit gd3Apply
			  end if
			  put gdObjects[n]["position"] into v
			  -- (a place worked out from a node not made here, as a PathFollow3D's, is not three numbers: the node stays where it was)
			  if the number of items of v is not 3 then put gdObjects[n]["@w:position"] into v
			  if v is not gdObjects[n]["@w:position"] then
			    set the position of node3D id ni to v
			    put v into gdObjects[n]["@w:position"]
			  end if
			  put gdObjects[n]["rotation"] into v
			  if v is not gdObjects[n]["@w:rotR"] then
			    put v into gdObjects[n]["@w:rotR"]
			    put gd3Deg(v) into v
			    set the rotation of node3D id ni to v
			    put v into gdObjects[n]["@w:rotation"]
			  end if
			  put gdObjects[n]["scale"] into v
			  if v is not gdObjects[n]["@w:scale"] then
			    if v is "0,0,0" then put "0.0001,0.0001,0.0001" into v
			    set the scale of node3D id ni to v
			    put gdObjects[n]["scale"] into gdObjects[n]["@w:scale"]
			  end if
			  put gdObjects[n]["visible"] is not false into v
			  if v is not gdObjects[n]["@w:visible"] then
			    set the visible of node3D id ni to v
			    put v into gdObjects[n]["@w:visible"]
			  end if
			  put gd3Kind(gdObjects[n]["@class"]) into k
			  if k is "mesh" then gd3ApplyMesh n, ni
			  else if k is "camera" then gd3ApplyCamera n, ni
			  else if k is "light" then gd3ApplyLight n, ni
			  else if k is "env" then gd3ApplyEnv n
			  else if k is "particles" then gd3ApplyParticles n, ni
			  else if k is "multimesh" then gd3ApplyMulti n, ni
			  else if k is "label" or k is "sprite" then gd3ApplyBoard n, ni
			  else if k is "shape" then gd3ApplyShape n, ni
			  if fresh then
			    repeat for each line c in gdObjects[n]["@kids"]
			      if gdObjects[c]["@3d"] is true then gd3Apply c
			    end repeat
			  end if
			end gd3Apply""");
		h("""
			-- A node left the tree: its 3D objects and its children's go
			on gd3Drop n
			  global gdObjects, gd3Made, gd3Boards, gd3Count
			  put gdObjects[n]["@3id"] into ni
			  if ni is empty then exit gd3Drop
			  put empty into gdObjects[n]["@3id"]
			  put max(0, gd3Count - 1) into gd3Count
			  if gdObjects[n]["@board"] is not empty then
			    if there is a card field id (gdObjects[n]["@board"]) then delete card field id (gdObjects[n]["@board"])
			    put empty into gdObjects[n]["@board"]
			  end if
			  if gdObjects[n]["@emit"] is not empty then
			    if there is a node3D id (gdObjects[n]["@emit"]) then delete node3D id (gdObjects[n]["@emit"])
			    put empty into gdObjects[n]["@emit"]
			  end if
			  repeat for each line m in gdObjects[n]["@multi"]
			    if there is a node3D id m then delete node3D id m
			  end repeat
			  put empty into gdObjects[n]["@multi"]
			  if there is a node3D id ni then delete node3D id ni
			end gd3Drop""");
		h("""
			-- The card shown again: the 3D objects went with the card left, they are made again (those made while the card opened,
			-- reading where a node is in _ready, are still there: kept)
			on gd3Shown
			  global gdObjects, gd3Made, gd3Boards, gd3Of, gd3Count
			  put empty into kept
			  repeat for each line n in gd3Made
			    if n is empty then next repeat
			    put gdObjects[n]["@3id"] into ni
			    if ni is not empty then
			      if there is a node3D id ni then
			        put n & return after kept
			        next repeat
			      end if
			    end if
			    put empty into gdObjects[n]["@3id"]
			    put empty into gdObjects[n]["@board"]
			    put empty into gdObjects[n]["@emit"]
			    put empty into gdObjects[n]["@multi"]
			    gd3Touch n
			  end repeat
			  put kept into gd3Made
			  put the number of lines of kept into gd3Count
			  if kept is empty then
			    put empty into gd3Boards
			    put empty into gd3Of
			  end if
			end gd3Shown""");
		h("""
			-- Radians to degrees and back, item by item
			function gd3Deg v
			  return (item 1 of v) * 180 / pi & "," & (item 2 of v) * 180 / pi & "," & (item 3 of v) * 180 / pi
			end gd3Deg""");
		h("""
			function gd3Rad v
			  return (item 1 of v) * pi / 180 & "," & (item 2 of v) * pi / 180 & "," & (item 3 of v) * pi / 180
			end gd3Rad""");
		h("""
			-- A Godot colour (0 to 1) as the card's (0 to 255)
			function gd3Col c
			  if c is empty then return "255,255,255"
			  return max(0, min(255, round((item 1 of c) * 255))) & "," & max(0, min(255, round((item 2 of c) * 255))) & "," & max(0, min(255, round((item 3 of c) * 255)))
			end gd3Col""");
		h("""
			on gd3ApplyCamera n, ni
			  global gdObjects
			  put gdObjects[n]["fov"] & "," & gdObjects[n]["near"] & "," & gdObjects[n]["far"] & "," & gdObjects[n]["projection"] & "," & gdObjects[n]["size"] into v
			  if v is not gdObjects[n]["@w:cam"] then
			    set the fieldOfView of node3D id ni to gdObjects[n]["fov"]
			    set the near of node3D id ni to max(0.01, gdObjects[n]["near"])
			    set the far of node3D id ni to gdObjects[n]["far"]
			    if gdObjects[n]["projection"] is 1 then
			      set the projection of node3D id ni to orthographic
			      set the height of node3D id ni to max(0.01, gdObjects[n]["size"])
			    else
			      set the projection of node3D id ni to perspective
			    end if
			    put v into gdObjects[n]["@w:cam"]
			  end if
			  -- (the camera shown: the current one; none current, the first in the tree as Godot's)
			  if gdObjects[n]["current"] is true or the camera of this card is empty then
			    put "gd" & char 2 to length(n) of n into nm
			    if the camera of this card is not nm then set the camera of this card to nm
			  end if
			end gd3ApplyCamera""");
		h("""
			on gd3ApplyLight n, ni
			  global gdObjects
			  put gdObjects[n]["light_color"] & "/" & gdObjects[n]["light_energy"] & "/" & gdObjects[n]["omni_range"] & "/" & gdObjects[n]["spot_range"] & "/" & gdObjects[n]["spot_angle"] into v
			  if v is gdObjects[n]["@w:look"] then exit gd3ApplyLight
			  put v into gdObjects[n]["@w:look"]
			  set the color of node3D id ni to gd3Col(gdObjects[n]["light_color"])
			  set the intensity of node3D id ni to max(0, gdObjects[n]["light_energy"])
			  if gdObjects[n]["@class"] is "OmniLight3D" then set the range of node3D id ni to gdObjects[n]["omni_range"]
			  if gdObjects[n]["@class"] is "SpotLight3D" then
			    set the range of node3D id ni to gdObjects[n]["spot_range"]
			    set the outerConeAngle of node3D id ni to gdObjects[n]["spot_angle"]
			    set the innerConeAngle of node3D id ni to gdObjects[n]["spot_angle"] * 0.8
			  end if
			end gd3ApplyLight""");
		h("""
			-- A WorldEnvironment: the card's sky, ambient light and fog
			on gd3ApplyEnv n
			  global gdObjects
			  put gdObjects[n]["environment"] into e
			  if e is empty then exit gd3ApplyEnv
			  put gdObjects[e]["background_mode"] into bm
			  put empty into sky
			  if bm is 1 then put gd3Col(gdObjects[e]["background_color"]) into sky
			  if bm is 2 then
			    put gdObjects[e]["sky"] into s
			    if s is not empty then put gdObjects[s]["sky_material"] into s
			    if s is not empty and gdObjects[s]["sky_horizon_color"] is not empty then
			      put gd3Col(gdV4Lerp(gdObjects[s]["sky_horizon_color"], gdObjects[s]["sky_top_color"], 0.4)) into sky
			    else
			      put "120,150,190" into sky
			    end if
			  end if
			  put sky & "/" & gdObjects[e]["ambient_light_color"] & "/" & gdObjects[e]["ambient_light_energy"] & "/" & gdObjects[e]["fog_enabled"] & "/" & gdObjects[e]["fog_light_color"] & "/" & gdObjects[e]["fog_density"] into v
			  if v is gdObjects[n]["@w:env"] then exit gd3ApplyEnv
			  put v into gdObjects[n]["@w:env"]
			  if sky is not empty and the skyColor of this card is not sky then set the skyColor of this card to sky
			  if gdObjects[e]["ambient_light_source"] is not 1 then
			    put gd3Col(gdObjects[e]["ambient_light_color"]) into amb
			    if amb is not "0,0,0" and the ambientColor of this card is not amb then set the ambientColor of this card to amb
			    put max(0, gdObjects[e]["ambient_light_energy"]) into amb
			    if the ambientIntensity of this card is not amb then set the ambientIntensity of this card to amb
			  end if
			  put empty into f
			  if gdObjects[e]["fog_enabled"] is true then put gd3Col(gdObjects[e]["fog_light_color"]) & ",0," & round(3 / max(0.0005, gdObjects[e]["fog_density"])) into f
			  if the fog of this card is not f then set the fog of this card to f
			end gd3ApplyEnv""");
		h("""
			function gdV4Lerp a, b, t
			  put empty into r
			  repeat with i = 1 to the number of items of a
			    put (item i of a) + ((item i of b) - (item i of a)) * t into item i of r
			  end repeat
			  return r
			end gdV4Lerp""");
		h("""
			-- A Label3D or a Sprite3D: a field (a picture's shape) in the card's 3D space where its node is (an empty model3D)
			on gd3ApplyBoard n, ni
			  global gdObjects
			  put gdObjects[n]["@board"] into f
			  if f is empty or there is no card field id f then
			    spawn field
			    put last word of it into f
			    put f into gdObjects[n]["@board"]
			    set the lockText of card field id f to true
			    set the style of card field id f to transparent
			    set the textAlign of card field id f to center
			    set the space3D of card field id f to world
			    put "-" into gdObjects[n]["@w:board"]
			  end if
			  put gdObjects[n]["text"] & "/" & gdObjects[n]["font_size"] & "/" & gdObjects[n]["pixel_size"] & "/" & gdObjects[n]["modulate"] & "/" & gdObjects[n]["billboard"] & "/" & gdObjects[n]["outline_size"] & "/" & gdObjects[n]["outline_modulate"] into v
			  if v is gdObjects[n]["@w:board"] then exit gd3ApplyBoard
			  put v into gdObjects[n]["@w:board"]
			  put gdObjects[n]["text"] into t
			  put max(4, round(gdObjects[n]["font_size"] * gdObjects[n]["pixel_size"] * 100)) into ts
			  set the textSize of card field id f to ts
			  put 1 into w
			  repeat for each line l in t
			    put max(w, length(l)) into w
			  end repeat
			  put max(1, the number of lines of t) into h
			  -- (the outline round the letters: half Godot's outline_size past them, at the text's scale; none when see-through)
			  put max(0, gdObjects[n]["outline_size"]) * ts / max(1, gdObjects[n]["font_size"]) / 2 into ow
			  if item 4 of gdObjects[n]["outline_modulate"] is 0 then put 0 into ow
			  put min(100, ow) into ow
			  set the width of card field id f to round(w * ts * 0.62) + 8 + 2 * round(ow)
			  set the height of card field id f to round(h * ts * 1.3) + 4 + 2 * round(ow)
			  set the textColor of card field id f to gd3Col(gdObjects[n]["modulate"])
			  set the textOutlineWidth of card field id f to ow
			  if ow > 0 then set the textOutlineColor of card field id f to gd3Col(gdObjects[n]["outline_modulate"])
			  put t into card field id f
			  set the billboard of card field id f to gdObjects[n]["billboard"] is not 0
			end gd3ApplyBoard""");
		h("""
			-- Each step: the fields of Label3Ds where their nodes are in the world (and shown with them)
			on gd3BoardsFollow
			  global gdObjects, gd3Boards
			  put empty into keep
			  repeat for each line n in gd3Boards
			    put gdObjects[n]["@3id"] into ni
			    put gdObjects[n]["@board"] into f
			    if ni is empty or f is empty then next repeat
			    if there is no node3D id ni or there is no card field id f then next repeat
			    put n & return after keep
			    put the worldPosition of node3D id ni into w
			    if w is not gdObjects[n]["@w:at"] then
			      set the position3D of card field id f to w
			      put w into gdObjects[n]["@w:at"]
			    end if
			    put gd3Visible(n) into s
			    if s is not gdObjects[n]["@w:shown"] then
			      set the visible of card field id f to s
			      put s into gdObjects[n]["@w:shown"]
			    end if
			  end repeat
			  put keep into gd3Boards
			end gd3BoardsFollow""");
		h("""
			-- Whether a node and the 3D nodes it is in are visible
			function gd3Visible n
			  global gdObjects
			  repeat 64 times
			    if n is empty or char 1 of n is not "@" then return true
			    if gdObjects[n]["visible"] is false then return false
			    put gdObjects[n]["@parent"] into n
			  end repeat
			  return true
			end gd3Visible""");
		h("""
			-- A CPUParticles3D: an emitter3D in its node
			on gd3ApplyParticles n, ni
			  global gdObjects
			  put gdObjects[n]["@emit"] into e
			  if e is empty or there is no node3D id e then
			    spawn emitter3D on node3D id ni
			    put last word of it into e
			    put e into gdObjects[n]["@emit"]
			    put "-" into gdObjects[n]["@w:emit"]
			  end if
			  -- (a one-shot burst: emitted when emitting is set, which is then false again as Godot's after its burst)
			  put gdObjects[n]["emitting"] is true and gdObjects[n]["one_shot"] is not true into flowing
			  put flowing & "/" into v
			  repeat for each item p in "amount,lifetime,one_shot,explosiveness,direction,spread,gravity,initial_velocity_min,initial_velocity_max,scale_amount_min,scale_amount_max,color,emission_shape,emission_sphere_radius,emission_box_extents,mesh"
			    put gdObjects[n][p] & "/" after v
			  end repeat
			  if v is not gdObjects[n]["@w:emit"] then
			    put v into gdObjects[n]["@w:emit"]
			    gd3EmitterSet n, e, flowing
			  end if
			  if gdObjects[n]["one_shot"] is true and gdObjects[n]["emitting"] is true and gd3Visible(n) then
			    emit max(1, gdObjects[n]["amount"]) from node3D id e
			    put false into gdObjects[n]["emitting"]
			  end if
			end gd3ApplyParticles""");
		h("""
			on gd3EmitterSet n, e, flowing
			  global gdObjects
			  put max(0.05, gdObjects[n]["lifetime"]) into life
			  set the lifetime of node3D id e to life
			  set the speed of node3D id e to max(0, gdObjects[n]["initial_velocity_min"]) & "," & max(0, gdObjects[n]["initial_velocity_max"])
			  put gdObjects[n]["direction"] into d
			  if item 3 of d is empty then put d & ",0" into d
			  if gdV3Len(d) < 0.0001 then put "0,1,0" into d
			  set the direction of node3D id e to d
			  set the spread of node3D id e to max(0, min(180, gdObjects[n]["spread"]))
			  put gdObjects[n]["gravity"] into g
			  if item 3 of g is empty then put g & ",0" into g
			  set the gravity of node3D id e to g
			  -- (a particle's size: its mesh's, by the scale)
			  put 0.1 into s
			  put gdObjects[n]["mesh"] into m
			  if m is not empty then
			    if gdObjects[m]["radius"] is not empty then put gdObjects[m]["radius"] * 2 into s
			    else if gdObjects[m]["size"] is not empty then put item 1 of gdObjects[m]["size"] into s
			  end if
			  set the size of node3D id e to max(0.005, s * gdObjects[n]["scale_amount_max"]) & "," & max(0.005, s * gdObjects[n]["scale_amount_min"])
			  set the color of node3D id e to gd3Col(gdObjects[n]["color"])
			  put gdObjects[n]["emission_shape"] into es
			  if es is 1 then set the emitShape of node3D id e to "sphere " & gdObjects[n]["emission_sphere_radius"]
			  else if es is 2 then set the emitShape of node3D id e to "shell " & gdObjects[n]["emission_sphere_radius"]
			  else if es is 3 then set the emitShape of node3D id e to "box " & gdV3Mul(gdObjects[n]["emission_box_extents"], 2)
			  else set the emitShape of node3D id e to point
			  if flowing then set the emitRate of node3D id e to max(1, gdObjects[n]["amount"]) / life
			  else set the emitRate of node3D id e to 0
			end gd3EmitterSet""");
		h("""
			-- A MultiMeshInstance3D: a model3D for each of its multimesh's instances (at most 400), in its node
			on gd3ApplyMulti n, ni
			  global gdObjects
			  put gdObjects[n]["multimesh"] into mm
			  if mm is empty then exit gd3ApplyMulti
			  put gdObjects[mm]["mesh"] into m
			  put min(400, gdObjects[mm]["instance_count"]) into cnt
			  put cnt & "/" & m & "/" & gdObjects[mm]["@rev"] into v
			  if v is gdObjects[n]["@w:multi"] then exit gd3ApplyMulti
			  put v into gdObjects[n]["@w:multi"]
			  repeat for each line k in gdObjects[n]["@multi"]
			    if there is a node3D id k then delete node3D id k
			  end repeat
			  put empty into gdObjects[n]["@multi"]
			  if m is empty then exit gd3ApplyMulti
			  put gd3MeshKey(m) into key
			  repeat with i = 0 to cnt - 1
			    spawn model3D from mesh on node3D id ni
			    put last word of it into k
			    put k & return after gdObjects[n]["@multi"]
			    gd3SetMesh k, m, key
			    put gdObjects[mm]["@xf"][i] into xf
			    if xf is not empty then
			      set the position of node3D id k to item 10 to 12 of xf
			      set the rotation of node3D id k to gd3Deg(gdBasEuler(item 1 to 9 of xf))
			      set the scale of node3D id k to gdBasScale(item 1 to 9 of xf)
			    end if
			    put gdObjects[mm]["@col"][i] into c
			    if c is empty then put gd3MatColor(gd3MeshMat(m)) into c
			    set the color of node3D id k to gd3Col(c)
			  end repeat
			end gd3ApplyMulti""");
		h("""
			-- Node3D.look_at(): its -Z toward a point of the world (Godot's up unless given)
			on gd3LookAt n, t, up
			  put gd3Global(n, "global_position") into w
			  put gdV3Sub(t, w) into d
			  if gdV3Len(d) < 0.000001 then exit gd3LookAt
			  if up is empty then put "0,1,0" into up
			  gd3SetGlobal n, "global_rotation", gdBasEuler(gdBasLook(d, up))
			end gd3LookAt""");
		h("""
			on gd3LookFrom n, w, t, up
			  gd3SetGlobal n, "global_position", w
			  gd3LookAt n, t, up
			end gd3LookFrom""");
		h("""
			-- rotate_x() … rotate(): turned round an axis of its parent's space; rotate_object_local(): of its own
			on gd3Rotate n, ax, ang, loc
			  global gdObjects
			  put gdObjects[n]["rotation"] into r
			  if ax is "y" and not loc then
			    -- (round the parent's up: Godot's YXZ turn's y)
			    put (item 2 of r) + ang into item 2 of r
			    put r into gdObjects[n]["rotation"]
			    gd3Touch n
			    exit gd3Rotate
			  end if
			  if ax is "x" then put "1,0,0" into ax
			  if ax is "y" then put "0,1,0" into ax
			  if ax is "z" then put "0,0,1" into ax
			  put gdBasMake(r, "1,1,1") into b
			  put gdBasAxis(gdV3Norm(ax), ang) into q
			  if loc then put gdBasMul(b, q) into b
			  else put gdBasMul(q, b) into b
			  put gdBasEuler(b) into gdObjects[n]["rotation"]
			  gd3Touch n
			end gd3Rotate""");
		h("""
			-- translate(): moved in its own space (by its turn and scale); global_translate(): in the world's
			on gd3Translate n, v, loc
			  global gdObjects
			  if loc then
			    put gdV3Add(gdObjects[n]["position"], gdBasXf(gdBasMake(gdObjects[n]["rotation"], gdObjects[n]["scale"]), v)) into gdObjects[n]["position"]
			    gd3Touch n
			  else
			    gd3SetGlobal n, "global_position", gdV3Add(gd3Global(n, "global_position"), v)
			  end if
			end gd3Translate""");
		h("""
			-- A ShaderMaterial's parameter: kept, its users shown again
			on gd3Param m, k, v
			  global gdObjects
			  put v into gdObjects[m]["p:" & k]
			  add 1 to gdObjects[m]["@rev"]
			  repeat for each line u in gdObjects[m]["@users"]
			    gd3Touch u
			  end repeat
			end gd3Param""");
		h("""
			on gd3Restart n
			  global gdObjects
			  put true into gdObjects[n]["emitting"]
			  gd3Touch n
			end gd3Restart""");
		h("""
			on gdAmClear m
			  global gdObjects
			  put 0 into gdObjects[m]["@surfs"]
			  put empty into gdObjects[m]["@mats"]
			  add 1 to gdObjects[m]["@rev"]
			  repeat for each line u in gdObjects[m]["@users"]
			    gd3Touch u
			  end repeat
			end gdAmClear""");
		h("""
			-- A point of the world in a camera's space (its -Z forward)
			function gd3InCamera c, p
			  put gd3Global(c, "global_position") into w
			  put gdBasMake(gd3Global(c, "global_rotation"), "1,1,1") into b
			  return gdBasXf(gdBasT(b), gdV3Sub(p, w))
			end gd3InCamera""");
		h("""
			-- Camera3D.unproject_position(): where a point of the world is on the card (the card's 3D space fills it)
			function gd3Unproject c, p
			  global gdObjects
			  put gd3InCamera(c, p) into q
			  put the width of this card into w
			  put the height of this card into h
			  -- (a camera not made here, as one in a SubViewport: Godot's own values, 75 degrees, size 1)
			  put gdObjects[c]["fov"] into fv
			  if fv is not a number or fv <= 0 then put 75 into fv
			  if gdObjects[c]["projection"] is 1 then
			    put gdObjects[c]["size"] into sz
			    if sz is not a number then put 1 into sz
			    put h / max(0.001, sz) into f
			    return w / 2 + (item 1 of q) * f & "," & h / 2 - (item 2 of q) * f
			  end if
			  put (h / 2) / tan(fv * pi / 360) into f
			  put max(0.0001, abs(item 3 of q)) into z
			  return w / 2 + (item 1 of q) * f / z & "," & h / 2 - (item 2 of q) * f / z
			end gd3Unproject""");
		h("""
			function gd3Behind c, p
			  return item 3 of gd3InCamera(c, p) >= 0
			end gd3Behind""");
		h("""
			-- Camera3D.project_ray_origin() / project_ray_normal(): the ray through a point of the card
			function gd3RayFrom c, pt
			  global gdObjects
			  if gdObjects[c]["projection"] is not 1 then return gd3Global(c, "global_position")
			  put gdObjects[c]["size"] / the height of this card into f
			  put ((item 1 of pt) - the width of this card / 2) * f & "," & (the height of this card / 2 - (item 2 of pt)) * f & ",0" into q
			  return gdV3Add(gd3Global(c, "global_position"), gdBasXf(gdBasMake(gd3Global(c, "global_rotation"), "1,1,1"), q))
			end gd3RayFrom""");
		h("""
			function gd3RayDir c, pt
			  global gdObjects
			  put gdBasMake(gd3Global(c, "global_rotation"), "1,1,1") into b
			  if gdObjects[c]["projection"] is 1 then return gdNeg(item 7 to 9 of b)
			  put gdObjects[c]["fov"] into fv
			  if fv is not a number or fv <= 0 then put 75 into fv
			  put (the height of this card / 2) / tan(fv * pi / 360) into f
			  put ((item 1 of pt) - the width of this card / 2) & "," & (the height of this card / 2 - (item 2 of pt)) & "," & -f into q
			  return gdV3Norm(gdBasXf(b, q))
			end gd3RayDir""");
		h("""
			function gdBasT b
			  return item 1 of b & "," & item 4 of b & "," & item 7 of b & "," & item 2 of b & "," & item 5 of b & "," & item 8 of b & "," & item 3 of b & "," & item 6 of b & "," & item 9 of b
			end gdBasT""");
		h("""
			-- A basis's axes made unit and square to each other (x kept, then y)
			function gdBasOrtho b
			  put gdV3Norm(item 1 to 3 of b) into x
			  put item 4 to 6 of b into y
			  put gdV3Norm(gdV3Sub(y, gdV3Mul(x, gdV3Dot(x, y)))) into y
			  return x & "," & y & "," & gdV3Cross(x, y)
			end gdBasOrtho""");
		h("""
			-- Two transforms (or bases) between: the turn's angles and the rest by t
			function gdXf3Lerp a, b, t
			  put gdBasEuler(item 1 to 9 of a) into ra
			  put gdBasEuler(item 1 to 9 of b) into rb
			  repeat with i = 1 to 3
			    put (item i of rb) - (item i of ra) into d
			    put d - 2 * pi * round(d / (2 * pi)) into d
			    put (item i of ra) + d * t into item i of r
			  end repeat
			  put gdV3Lerp(gdBasScale(item 1 to 9 of a), gdBasScale(item 1 to 9 of b), t) into sc
			  put gdBasMake(r, sc) into m
			  if the number of items of a < 12 then return m
			  return m & "," & gdV3Lerp(item 10 to 12 of a, item 10 to 12 of b, t)
			end gdXf3Lerp""");
	}

	/** Meshes and materials: a Godot mesh as a primitive of the card's 3D space or as a mesh of points and triangles; a material's colour */
	private static void meshes() {
		h("""
			-- A mesh as a primitive ("box 0.5,0.5,0.5") or a mesh of points made here ("mesh:" and what it is made from)
			function gd3MeshKey m
			  global gdObjects
			  put gdObjects[m]["@class"] into c
			  if c is "BoxMesh" then
			    put gdObjects[m]["size"] into z
			    return "box " & (item 1 of z) / 2 & "," & (item 2 of z) / 2 & "," & (item 3 of z) / 2
			  end if
			  if c is "SphereMesh" then
			    put gdObjects[m]["radius"] into r
			    put max(6, min(32, gdObjects[m]["radial_segments"])) into seg
			    put max(4, min(16, gdObjects[m]["rings"])) into rg
			    if abs(gdObjects[m]["height"] - 2 * r) < 0.001 then return "sphere " & r & "," & seg & "," & rg
			    return "mesh:sphere " & r & "," & gdObjects[m]["height"] & "," & seg & "," & rg
			  end if
			  if c is "CylinderMesh" then
			    put max(6, min(32, gdObjects[m]["radial_segments"])) into seg
			    if abs(gdObjects[m]["top_radius"] - gdObjects[m]["bottom_radius"]) < 0.0001 then return "cylinder " & gdObjects[m]["top_radius"] & "," & gdObjects[m]["height"] / 2 & "," & seg
			    return "mesh:cone " & gdObjects[m]["top_radius"] & "," & gdObjects[m]["bottom_radius"] & "," & gdObjects[m]["height"] & "," & seg
			  end if
			  if c is "CapsuleMesh" then
			    put gdObjects[m]["radius"] into r
			    return "capsule " & r & "," & max(0.001, gdObjects[m]["height"] / 2 - r) & "," & max(6, min(32, gdObjects[m]["radial_segments"])) & ",4"
			  end if
			  if c is "PlaneMesh" and gdObjects[m]["orientation"] is 1 then
			    put gdObjects[m]["size"] into z
			    return "plane " & (item 1 of z) / 2 & "," & (item 2 of z) / 2 & ",1,1"
			  end if
			  if c is "PlaneMesh" or c is "QuadMesh" then return "mesh:quad " & gdObjects[m]["size"] & "," & gdObjects[m]["orientation"]
			  if c is "PrismMesh" then return "mesh:prism " & gdObjects[m]["size"] & "," & gdObjects[m]["left_to_right"]
			  if c is "TorusMesh" then return "mesh:torus " & gdObjects[m]["inner_radius"] & "," & gdObjects[m]["outer_radius"] & "," & max(6, min(32, gdObjects[m]["rings"])) & "," & max(4, min(16, gdObjects[m]["ring_segments"]))
			  return "mesh:" & m & ":" & gdObjects[m]["@rev"]
			end gd3MeshKey""");
		h("""
			-- A node's model given a mesh
			on gd3SetMesh ni, m, key
			  global gdObjects
			  if char 1 to 5 of key is not "mesh:" then
			    set the primitive of node3D id ni to key
			    exit gd3SetMesh
			  end if
			  gd3MeshData m, key
			  set the triangles of node3D id ni to empty
			  set the vertices of node3D id ni to gdObjects[m]["@v"]
			  set the triangles of node3D id ni to gdObjects[m]["@t"]
			  if gdObjects[m]["@n"] is not empty then set the normals of node3D id ni to gdObjects[m]["@n"]
			  if gdObjects[m]["@uv"] is not empty then set the uvs of node3D id ni to gdObjects[m]["@uv"]
			end gd3SetMesh""");
		h("""
			-- A mesh node: its mesh and its material's colour
			on gd3ApplyMesh n, ni
			  global gdObjects
			  put gdObjects[n]["mesh"] into m
			  if m is empty then
			    if gdObjects[n]["@w:mesh"] is not "none" then
			      set the triangles of node3D id ni to empty
			      set the vertices of node3D id ni to empty
			      put "none" into gdObjects[n]["@w:mesh"]
			    end if
			    exit gd3ApplyMesh
			  end if
			  put gd3MeshKey(m) into key
			  if key is not gdObjects[n]["@w:mesh"] then
			    gd3SetMesh ni, m, key
			    put key into gdObjects[n]["@w:mesh"]
			    put "-" into gdObjects[n]["@w:mat"]
			  end if
			  put gd3MatOf(n) into mat
			  put mat & ":" & gdObjects[mat]["@rev"] & ":" & gdObjects[m]["@slots"] & ":" & gdObjects[m]["@mats"] into mk
			  if mk is gdObjects[n]["@w:mat"] then exit gd3ApplyMesh
			  put mk into gdObjects[n]["@w:mat"]
			  gd3MatApply ni, n, m, mat
			end gd3ApplyMesh""");
		h("""
			-- The material a mesh node is drawn with: its override, its surface's override, its mesh's
			function gd3MatOf n
			  global gdObjects
			  if gdObjects[n]["material_override"] is not empty then return gdObjects[n]["material_override"]
			  if gdObjects[n]["@sov0"] is not empty then return gdObjects[n]["@sov0"]
			  return gd3MeshMat(gdObjects[n]["mesh"])
			end gd3MatOf""");
		h("""
			function gd3MeshMat m
			  global gdObjects
			  if m is empty then return empty
			  if gdObjects[m]["material"] is not empty then return gdObjects[m]["material"]
			  return line 1 of gdObjects[m]["@mats"]
			end gd3MeshMat""");
		h("""
			-- A material's colour (0 to 1, r,g,b,a): a StandardMaterial3D's albedo, a ShaderMaterial's first colour parameter
			function gd3MatColor mat
			  global gdObjects
			  if mat is empty then return "1,1,1,1"
			  if gdObjects[mat]["@class"] is "ShaderMaterial" then
			    put empty into best
			    repeat for each line k in the keys of gdObjects[mat]
			      if char 1 to 2 of k is not "p:" then next repeat
			      put gdObjects[mat][k] into v
			      if the number of items of v < 3 or the number of items of v > 4 or not (item 1 of v is a number) then next repeat
			      if k contains "color" or k contains "tint" or k contains "albedo" then return v
			      if best is empty then put v into best
			    end repeat
			    if best is empty then return "1,1,1,1"
			    return best
			  end if
			  if gdObjects[mat]["albedo_color"] is empty then return "1,1,1,1"
			  return gdObjects[mat]["albedo_color"]
			end gd3MatColor""");
		h("""
			-- A mesh node's slots coloured: each slot's material (the node's, else its surface's) by the slot's vertex colour
			on gd3MatApply ni, n, m, mat
			  global gdObjects
			  put gdObjects[m]["@slots"] into sl
			  if sl is empty then put "0|1,1,1,1" into sl
			  put 0 into i
			  repeat for each line l in sl
			    add 1 to i
			    put mat into mt
			    put offset("|", l) into bar
			    put char 1 to bar - 1 of l into sf
			    if gdObjects[n]["material_override"] is empty and gdObjects[n]["@sov" & sf] is not empty then put gdObjects[n]["@sov" & sf] into mt
			    else if gdObjects[n]["material_override"] is empty and line sf + 1 of gdObjects[m]["@mats"] is not empty then put line sf + 1 of gdObjects[m]["@mats"] into mt
			    put gd3MatColor(mt) into c
			    put char bar + 1 to length(l) of l into vc
			    if gdObjects[mt]["vertex_color_use_as_albedo"] is true or mt is empty then put gdV4Mul(c, vc) into c
			    set the color of material3D i of model3D id ni to gd3Col(c)
			    if mt is empty then next repeat
			    if gdObjects[mt]["transparency"] > 0 and item 4 of c < 1 then set the alpha of material3D i of model3D id ni to max(0, item 4 of c)
			    if gdObjects[mt]["shading_mode"] is 0 then set the unlit of material3D i of model3D id ni to true
			    if gdObjects[mt]["emission_enabled"] is true then set the emissive of material3D i of model3D id ni to gd3Col(gdObjects[mt]["emission"])
			    if gdObjects[mt]["metallic"] is a number then set the metallic of material3D i of model3D id ni to max(0, min(1, gdObjects[mt]["metallic"]))
			    if gdObjects[mt]["roughness"] is a number then set the roughness of material3D i of model3D id ni to max(0, min(1, gdObjects[mt]["roughness"]))
			    if gdObjects[mt]["cull_mode"] is 2 then set the doubleSided of material3D i of model3D id ni to true
			  end repeat
			end gd3MatApply""");
		h("""
			function gdV4Mul a, b
			  put empty into r
			  repeat with i = 1 to max(the number of items of a, the number of items of b)
			    put item i of a into x
			    put item i of b into y
			    if x is empty then put 1 into x
			    if y is empty then put 1 into y
			    put x * y into item i of r
			  end repeat
			  return r
			end gdV4Mul""");
		h("""
			-- A mesh's points and triangles for the card's 3D space (made again when key changes): a primitive of Godot's the card
			-- has none of, or an ArrayMesh's surfaces; triangles turned to the card's front (Godot's front is clockwise), a slot for
			-- each surface and vertex colour ("@slots": "surface|r,g,b,a")
			on gd3MeshData m, key
			  global gdObjects
			  if gdObjects[m]["@key"] is key then exit gd3MeshData
			  put key into gdObjects[m]["@key"]
			  put char 6 to length(key) of key into what
			  if word 1 of what is among the items of "sphere,cone,quad,prism,torus" then
			    gd3Primitive m, what
			    exit gd3MeshData
			  end if
			  put empty into vs
			  put empty into ns
			  put empty into us
			  put empty into ts
			  put empty into slots
			  put empty into slotOf
			  put 0 into base
			  put true into allNormals
			  put true into allUvs
			  repeat with s = 0 to gdObjects[m]["@surfs"] - 1
			    put gdObjects[m]["@sv" & s] into sv
			    put the number of lines of sv into cnt
			    if cnt = 0 then next repeat
			    put sv & return after vs
			    if gdObjects[m]["@sn" & s] is empty then put false into allNormals
			    else put gdObjects[m]["@sn" & s] & return after ns
			    if gdObjects[m]["@su" & s] is empty then put false into allUvs
			    else put gdObjects[m]["@su" & s] & return after us
			    put gdObjects[m]["@sc" & s] into sc
			    put gd3OneColor(sc) into one
			    put gdObjects[m]["@si" & s] into si
			    if si is empty then
			      repeat with i = 0 to cnt - 1
			        put i & return after si
			      end repeat
			    end if
			    put 0 into k
			    repeat for each line ix in si
			      add 1 to k
			      put ix into tri[k]
			      if k < 3 then next repeat
			      put 0 into k
			      if one is not empty then put one into col
			      else put line tri[1] + 1 of sc into col
			      if col is empty then put "1,1,1,1" into col
			      put s & "|" & col into sk
			      if slotOf[sk] is empty then
			        put sk & return after slots
			        put the number of lines of slots into slotOf[sk]
			      end if
			      put (tri[1] + base + 1) & "," & (tri[3] + base + 1) & "," & (tri[2] + base + 1) & "," & slotOf[sk] & return after ts
			    end repeat
			    add cnt to base
			  end repeat
			  put vs into gdObjects[m]["@v"]
			  put ts into gdObjects[m]["@t"]
			  if allNormals then put ns into gdObjects[m]["@n"]
			  else put empty into gdObjects[m]["@n"]
			  if allUvs then put us into gdObjects[m]["@uv"]
			  else put empty into gdObjects[m]["@uv"]
			  put slots into gdObjects[m]["@slots"]
			end gd3MeshData""");
		h("""
			-- A surface's point colours as one (their mean) when they differ only a little (a clay's mottling: the card's models are
			-- coloured by face, one material for each colour), else empty
			function gd3OneColor sc
			  -- (in plain variables, not arrays: a surface has thousands of points; it stops at the first colour too far off)
			  if sc is empty then return empty
			  put 0 into cnt
			  put 0 into s1
			  put 0 into s2
			  put 0 into s3
			  put 0 into s4
			  repeat for each line l in sc
			    if l is empty then next repeat
			    put item 1 of l into v1
			    put item 2 of l into v2
			    put item 3 of l into v3
			    put item 4 of l into v4
			    if v1 is empty then put 1 into v1
			    if v2 is empty then put 1 into v2
			    if v3 is empty then put 1 into v3
			    if v4 is empty then put 1 into v4
			    if cnt = 0 then
			      put v1 into lo1
			      put v1 into hi1
			      put v2 into lo2
			      put v2 into hi2
			      put v3 into lo3
			      put v3 into hi3
			      put v4 into lo4
			      put v4 into hi4
			    end if
			    add 1 to cnt
			    add v1 to s1
			    add v2 to s2
			    add v3 to s3
			    add v4 to s4
			    if v1 < lo1 then put v1 into lo1
			    if v1 > hi1 then put v1 into hi1
			    if v2 < lo2 then put v2 into lo2
			    if v2 > hi2 then put v2 into hi2
			    if v3 < lo3 then put v3 into lo3
			    if v3 > hi3 then put v3 into hi3
			    if v4 < lo4 then put v4 into lo4
			    if v4 > hi4 then put v4 into hi4
			    if hi1 - lo1 > 0.25 or hi2 - lo2 > 0.25 or hi3 - lo3 > 0.25 or hi4 - lo4 > 0.25 then return empty
			  end repeat
			  if cnt = 0 then return empty
			  return s1 / cnt & "," & s2 / cnt & "," & s3 / cnt & "," & s4 / cnt
			end gd3OneColor""");
		h("""
			-- A primitive of Godot's the card's 3D space has none of: its points and triangles (front counterclockwise)
			on gd3Primitive m, what
			  global gdObjects
			  put empty into vs
			  put empty into ts
			  put word 2 of what into a
			  put word 1 of what into k
			  if k is "quad" then
			    put (item 1 of a) / 2 into hx
			    put (item 2 of a) / 2 into hy
			    if item 3 of a is 1 then
			      put -hx & ",0," & -hy & return & hx & ",0," & -hy & return & hx & ",0," & hy & return & -hx & ",0," & hy & return into vs
			      put "1,4,3" & return & "1,3,2" & return into ts
			    else if item 3 of a is 0 then
			      put "0," & -hy & "," & -hx & return & "0," & -hy & "," & hx & return & "0," & hy & "," & hx & return & "0," & hy & "," & -hx & return into vs
			      put "1,3,2" & return & "1,4,3" & return into ts
			    else
			      put -hx & "," & -hy & ",0" & return & hx & "," & -hy & ",0" & return & hx & "," & hy & ",0" & return & -hx & "," & hy & ",0" & return into vs
			      put "1,2,3" & return & "1,3,4" & return into ts
			    end if
			  else if k is "prism" then
			    put (item 1 of a) / 2 into hx
			    put (item 2 of a) / 2 into hy
			    put (item 3 of a) / 2 into hz
			    put -hx + (item 4 of a) * 2 * hx into tx
			    put tx & "," & hy & "," & hz & return & -hx & "," & -hy & "," & hz & return & hx & "," & -hy & "," & hz & return into vs
			    put tx & "," & hy & "," & -hz & return & -hx & "," & -hy & "," & -hz & return & hx & "," & -hy & "," & -hz & return after vs
			    put "1,2,3" & return & "4,6,5" & return & "1,4,5" & return & "1,5,2" & return & "1,3,6" & return & "1,6,4" & return & "2,5,6" & return & "2,6,3" & return into ts
			  else if k is "torus" then
			    put item 1 of a into ri
			    put item 2 of a into ro
			    put item 3 of a into nr
			    put item 4 of a into ns
			    put (ro + ri) / 2 into rc
			    put (ro - ri) / 2 into rt
			    repeat with i = 0 to nr - 1
			      put 2 * pi * i / nr into u
			      repeat with j = 0 to ns - 1
			        put 2 * pi * j / ns into v
			        put (rc + rt * cos(v)) * cos(u) & "," & rt * sin(v) & "," & (rc + rt * cos(v)) * sin(u) & return after vs
			      end repeat
			    end repeat
			    repeat with i = 0 to nr - 1
			      repeat with j = 0 to ns - 1
			        put i * ns + j + 1 into p1
			        put ((i + 1) mod nr) * ns + j + 1 into p2
			        put ((i + 1) mod nr) * ns + ((j + 1) mod ns) + 1 into p3
			        put i * ns + ((j + 1) mod ns) + 1 into p4
			        put p1 & "," & p3 & "," & p2 & return & p1 & "," & p4 & "," & p3 & return after ts
			      end repeat
			    end repeat
			  else
			    -- (a sphere of another height, a cone: rings of points from the bottom up)
			    if k is "sphere" then
			      put item 3 of a into seg
			      put item 4 of a into rg
			    else
			      put item 4 of a into seg
			      put 1 into rg
			    end if
			    repeat with i = 0 to rg
			      if k is "sphere" then
			        put pi * i / rg into t
			        put -cos(t) * (item 2 of a) / 2 into y
			        put sin(t) * (item 1 of a) into r
			      else
			        put (i / rg - 0.5) * (item 3 of a) into y
			        put item 2 of a + ((item 1 of a) - (item 2 of a)) * i / rg into r
			      end if
			      repeat with j = 0 to seg - 1
			        put 2 * pi * j / seg into u
			        put r * cos(u) & "," & y & "," & r * sin(u) & return after vs
			      end repeat
			    end repeat
			    repeat with i = 0 to rg - 1
			      repeat with j = 0 to seg - 1
			        put i * seg + j + 1 into p1
			        put i * seg + ((j + 1) mod seg) + 1 into p2
			        put (i + 1) * seg + ((j + 1) mod seg) + 1 into p3
			        put (i + 1) * seg + j + 1 into p4
			        put p1 & "," & p3 & "," & p2 & return & p1 & "," & p4 & "," & p3 & return after ts
			      end repeat
			    end repeat
			    if k is "cone" then
			      -- (its ends)
			      put the number of lines of vs into last
			      put "0," & -(item 3 of a) / 2 & ",0" & return & "0," & (item 3 of a) / 2 & ",0" & return after vs
			      repeat with j = 0 to seg - 1
			        put (last + 1) & "," & (j + 1) & "," & ((j + 1) mod seg + 1) & return after ts
			        put (last + 2) & "," & (seg + (j + 1) mod seg + 1) & "," & (seg + j + 1) & return after ts
			      end repeat
			    end if
			  end if
			  put vs into gdObjects[m]["@v"]
			  put ts into gdObjects[m]["@t"]
			  put empty into gdObjects[m]["@n"]
			  put empty into gdObjects[m]["@uv"]
			  put empty into gdObjects[m]["@slots"]
			end gd3Primitive""");
		// ---- SurfaceTool and ArrayMesh
		h("""
			-- SurfaceTool.begin() / clear(): no points yet
			on gdStBegin st
			  global gdObjects
			  repeat for each item k in "@vx,@i,@cn,@cuv,@cc,@mat"
			    put empty into gdObjects[st][k]
			  end repeat
			end gdStBegin""");
		h("""
			-- SurfaceTool.set_color() / set_normal() / set_uv(): for the points added after
			on gdStSet st, k, v
			  global gdObjects
			  put v into gdObjects[st][k]
			end gdStSet""");
		h("""
			on gdStVertex st, v
			  global gdObjects
			  put v & "|" & gdObjects[st]["@cn"] & "|" & gdObjects[st]["@cuv"] & "|" & gdObjects[st]["@cc"] & return after gdObjects[st]["@vx"]
			end gdStVertex""");
		h("""
			-- set_normal, set_uv, set_color and add_vertex one after another (GodotLogic.surfacePoints): one line of the point
			on gdStPoint st, n, uv, c, v
			  global gdObjects
			  put n into gdObjects[st]["@cn"]
			  put uv into gdObjects[st]["@cuv"]
			  put c into gdObjects[st]["@cc"]
			  put v & "|" & n & "|" & uv & "|" & c & return after gdObjects[st]["@vx"]
			end gdStPoint""");
		h("""
			on gdStIndex st, i
			  global gdObjects
			  put i & return after gdObjects[st]["@i"]
			end gdStIndex""");
		h("""
			-- SurfaceTool.commit([mesh]): its points as a surface of an ArrayMesh (a new one unless given)
			function gdStCommit st, m
			  global gdObjects
			  if m is empty then put gdUiNew("ArrayMesh", empty) into m
			  put gdObjects[m]["@surfs"] into s
			  if s is empty then put 0 into s
			  -- (the points as they were added, "point|normal|uv|colour" a line: the surface's four lists)
			  put empty into vs
			  put empty into ns
			  put empty into us
			  put empty into cs
			  put the itemDelimiter into dl
			  set the itemDelimiter to "|"
			  repeat for each line l in gdObjects[st]["@vx"]
			    put item 1 of l & return after vs
			    put item 2 of l & return after ns
			    put item 3 of l & return after us
			    put item 4 of l & return after cs
			  end repeat
			  set the itemDelimiter to dl
			  put vs into gdObjects[m]["@sv" & s]
			  if gdObjects[st]["@cn"] is empty and not (ns contains ",") then put empty into gdObjects[m]["@sn" & s]
			  else put ns into gdObjects[m]["@sn" & s]
			  if us contains "," then put us into gdObjects[m]["@su" & s]
			  else put empty into gdObjects[m]["@su" & s]
			  if cs contains "," then put cs into gdObjects[m]["@sc" & s]
			  else put empty into gdObjects[m]["@sc" & s]
			  put gdObjects[st]["@i"] into gdObjects[m]["@si" & s]
			  put s + 1 into gdObjects[m]["@surfs"]
			  put gdObjects[st]["@mat"] into line s + 1 of gdObjects[m]["@mats"]
			  add 1 to gdObjects[m]["@rev"]
			  repeat for each line u in gdObjects[m]["@users"]
			    gd3Touch u
			  end repeat
			  return m
			end gdStCommit""");
		h("""
			-- ArrayMesh.add_surface_from_arrays(primitive, arrays): its vertices, normals, colours, uvs and indices
			on gdAmAdd m, arrays
			  global gdObjects
			  put gdObjects[m]["@surfs"] into s
			  if s is empty then put 0 into s
			  repeat for each item k in "v0,n1,c3,u4,i12"
			    put empty into t
			    put arrays[char 2 to length(k) of k] into a
			    if a is an array then
			      repeat with i = 0 to the number of elements of a - 1
			        put a[i] & return after t
			      end repeat
			    end if
			    put t into gdObjects[m]["@s" & char 1 of k & s]
			  end repeat
			  put s + 1 into gdObjects[m]["@surfs"]
			  add 1 to gdObjects[m]["@rev"]
			  repeat for each line u in gdObjects[m]["@users"]
			    gd3Touch u
			  end repeat
			end gdAmAdd""");
		h("""
			-- Mesh.get_surface_count(): an ArrayMesh's surfaces, one for a primitive (BoxMesh…)
			function gd3SurfCount m
			  global gdObjects
			  if m is empty then return 0
			  if gdObjects[m]["@class"] is "ArrayMesh" then return 0 + gdObjects[m]["@surfs"]
			  return 1
			end gd3SurfCount""");
		h("""
			-- Mesh.surface_get_arrays(s): its points (ARRAY_VERTEX), normals, colours, uvs and the triangles' indices (ARRAY_INDEX, in
			-- Godot's order) as arrays; a primitive's points are made as the card's 3D space would draw it
			function gd3SurfArrays m, s
			  global gdObjects
			  put empty into r
			  repeat with i = 0 to 12
			    put empty into r[i]
			  end repeat
			  if gdObjects[m]["@class"] is "ArrayMesh" then
			    repeat for each item k in "v0,n1,c3,u4,i12"
			      put gdObjects[m]["@s" & char 1 of k & s] into t
			      if t is empty then next repeat
			      put empty into one
			      put 0 into j
			      repeat for each line l in t
			        put l into one[j]
			        add 1 to j
			      end repeat
			      put one into r[char 2 to length(k) of k]
			    end repeat
			    return r
			  end if
			  put gd3PrimPoints(m) into pm
			  put empty into one
			  put 0 into j
			  repeat for each line l in gdObjects[pm]["@v"]
			    put l into one[j]
			    add 1 to j
			  end repeat
			  put one into r[0]
			  put empty into one
			  put 0 into j
			  repeat for each line l in gdObjects[pm]["@t"]
			    put (item 1 of l) - 1 into one[j]
			    put (item 3 of l) - 1 into one[j + 1]
			    put (item 2 of l) - 1 into one[j + 2]
			    add 3 to j
			  end repeat
			  put one into r[12]
			  return r
			end gd3SurfArrays""");
		h("""
			-- A primitive mesh's points and triangles (kept with it until it changes): the card's own primitives made as points too
			function gd3PrimPoints m
			  global gdObjects
			  put gd3MeshKey(m) into key
			  put gdObjects[m]["@pts"] into pm
			  if pm is not empty then
			    if gdObjects[pm]["@ptsKey"] is key then return pm
			  end if
			  if pm is empty then
			    put gdMatNew("@points") into pm
			    put pm into gdObjects[m]["@pts"]
			  end if
			  put key into gdObjects[pm]["@ptsKey"]
			  if char 1 to 5 of key is "mesh:" then
			    gd3Primitive pm, char 6 to length(key) of key
			    return pm
			  end if
			  put word 2 of key into z
			  put word 1 of key into k
			  if k is "box" then
			    put item 1 of z into hx
			    put item 2 of z into hy
			    put item 3 of z into hz
			    put empty into vs
			    put empty into ts
			    -- (each face its own 4 points, so a colour per point stays on its face)
			    repeat for each line f in "1,0,0" & return & "-1,0,0" & return & "0,1,0" & return & "0,-1,0" & return & "0,0,1" & return & "0,0,-1"
			      put the number of lines of vs into b
			      repeat with q = 1 to 4
			        put item q of "-1,1,1,-1" into su
			        put item q of "-1,-1,1,1" into sv
			        if item 1 of f is not 0 then
			          put (item 1 of f) * hx & "," & su * hy & "," & sv * hz * (item 1 of f) & return after vs
			        else if item 2 of f is not 0 then
			          put sv * hx * (item 2 of f) & "," & (item 2 of f) * hy & "," & su * hz & return after vs
			        else
			          put su * hx * (item 3 of f) & "," & sv * hy & "," & (item 3 of f) * hz & return after vs
			        end if
			      end repeat
			      put (b + 1) & "," & (b + 2) & "," & (b + 3) & return & (b + 1) & "," & (b + 3) & "," & (b + 4) & return after ts
			    end repeat
			    put vs into gdObjects[pm]["@v"]
			    put ts into gdObjects[pm]["@t"]
			    return pm
			  end if
			  if k is "sphere" then
			    gd3Primitive pm, "sphere " & (item 1 of z) & "," & 2 * (item 1 of z) & "," & (item 2 of z) & "," & (item 3 of z)
			  else if k is "cylinder" then
			    gd3Primitive pm, "cone " & (item 1 of z) & "," & (item 1 of z) & "," & 2 * (item 2 of z) & "," & (item 3 of z)
			  else if k is "capsule" then
			    -- (a sphere of 9 rings, its halves pulled apart: the side between them)
			    gd3Primitive pm, "sphere " & (item 1 of z) & "," & 2 * (item 1 of z) & "," & (item 3 of z) & ",9"
			    put empty into vs
			    repeat for each line l in gdObjects[pm]["@v"]
			      if item 2 of l < 0 then put item 2 of l - (item 2 of z) into item 2 of l
			      else put item 2 of l + (item 2 of z) into item 2 of l
			      put l & return after vs
			    end repeat
			    put vs into gdObjects[pm]["@v"]
			  else if k is "plane" then
			    gd3Primitive pm, "quad " & 2 * (item 1 of z) & "," & 2 * (item 2 of z) & ",1"
			  else
			    put empty into gdObjects[pm]["@v"]
			    put empty into gdObjects[pm]["@t"]
			  end if
			  return pm
			end gd3PrimPoints""");
		h("""
			-- Mesh.surface_set_material(i, m) / set_surface_override_material(i, m)
			on gdAmMaterial m, i, mat
			  global gdObjects
			  put mat into line i + 1 of gdObjects[m]["@mats"]
			  add 1 to gdObjects[m]["@rev"]
			  repeat for each line u in gdObjects[m]["@users"]
			    gd3Use mat, u
			    gd3Touch u
			  end repeat
			end gdAmMaterial""");
		h("""
			on gd3SurfOverride n, i, mat
			  global gdObjects
			  put mat into gdObjects[n]["@sov" & i]
			  gd3Use mat, n
			  gd3Touch n
			end gd3SurfOverride""");
		h("""
			-- MultiMesh.set_instance_transform(i, t) / set_instance_color(i, c)
			on gdMmSet mm, k, i, v
			  global gdObjects
			  put v into gdObjects[mm][k][i]
			  add 1 to gdObjects[mm]["@rev"]
			  repeat for each line u in gdObjects[mm]["@users"]
			    gd3Touch u
			  end repeat
			end gdMmSet""");
		// ---- Basis and Transform3D: a basis is its x, y and z axes ("xx,xy,xz,yx,yy,yz,zx,zy,zz"), a transform those and its origin
		h("""
			-- The basis of a turn (radians, Godot's YXZ order) and a scale
			function gdBasMake r, s
			  put cos(item 1 of r) into cx
			  put sin(item 1 of r) into sx
			  put cos(item 2 of r) into cy
			  put sin(item 2 of r) into sy
			  put cos(item 3 of r) into cz
			  put sin(item 3 of r) into sz
			  if s is empty then put "1,1,1" into s
			  put item 1 of s into a1
			  put item 2 of s into a2
			  put item 3 of s into a3
			  return (cy * cz + sy * sx * sz) * a1 & "," & (cx * sz) * a1 & "," & (cy * sx * sz - sy * cz) * a1 & "," & (sy * sx * cz - cy * sz) * a2 & "," & (cx * cz) * a2 & "," & (sy * sz + cy * sx * cz) * a2 & "," & (sy * cx) * a3 & "," & (0 - sx) * a3 & "," & (cy * cx) * a3
			end gdBasMake""");
		h("""
			function gdBasScale b
			  return gdV3Len(item 1 to 3 of b) & "," & gdV3Len(item 4 to 6 of b) & "," & gdV3Len(item 7 to 9 of b)
			end gdBasScale""");
		h("""
			-- A basis's turn as Godot's YXZ angles (radians)
			function gdBasEuler b
			  put gdV3Norm(item 1 to 3 of b) into ax
			  put gdV3Norm(item 4 to 6 of b) into ay
			  put gdV3Norm(item 7 to 9 of b) into az
			  put item 2 of az into m12
			  put max(-1, min(1, 0 - m12)) into t
			  put atan(t / sqrt(max(0.0000001, 1 - t * t))) into x
			  if abs(m12) < 0.99999 then
			    put gdAtan2(item 1 of az, item 3 of az) into y
			    put gdAtan2(item 2 of ax, item 2 of ay) into z
			  else
			    put gdAtan2(0 - (item 3 of ax), item 1 of ax) into y
			    put 0 into z
			  end if
			  return x & "," & y & "," & z
			end gdBasEuler""");
		h("""
			-- Basis(axis, angle): the turn round a unit axis
			function gdBasAxis k, ang
			  return gdV3Rot("1,0,0", k, ang) & "," & gdV3Rot("0,1,0", k, ang) & "," & gdV3Rot("0,0,1", k, ang)
			end gdBasAxis""");
		h("""
			-- A basis times a vector (its axes by the vector's numbers)
			function gdBasXf b, v
			  return gdV3Add(gdV3Add(gdV3Mul(item 1 to 3 of b, item 1 of v), gdV3Mul(item 4 to 6 of b, item 2 of v)), gdV3Mul(item 7 to 9 of b, item 3 of v))
			end gdBasXf""");
		h("""
			function gdBasMul b, c
			  return gdBasXf(b, item 1 to 3 of c) & "," & gdBasXf(b, item 4 to 6 of c) & "," & gdBasXf(b, item 7 to 9 of c)
			end gdBasMul""");
		h("""
			-- The inverse of a basis (its transpose divided by the scales squared: a turn and a scale)
			function gdBasInv b
			  put empty into r
			  repeat with i = 1 to 3
			    put gdV3Len(item (i * 3 - 2) to (i * 3) of b) ^ 2 into l2
			    if l2 = 0 then put 1 into l2
			    put (item (i * 3 - 2) of b) / l2 into c[i][1]
			    put (item (i * 3 - 1) of b) / l2 into c[i][2]
			    put (item (i * 3) of b) / l2 into c[i][3]
			  end repeat
			  return c[1][1] & "," & c[2][1] & "," & c[3][1] & "," & c[1][2] & "," & c[2][2] & "," & c[3][2] & "," & c[1][3] & "," & c[2][3] & "," & c[3][3]
			end gdBasInv""");
		h("""
			function gdXf3Point t, v
			  return gdV3Add(gdBasXf(item 1 to 9 of t, v), item 10 to 12 of t)
			end gdXf3Point""");
		h("""
			function gdXf3Mul t, u
			  return gdBasMul(item 1 to 9 of t, item 1 to 9 of u) & "," & gdXf3Point(t, item 10 to 12 of u)
			end gdXf3Mul""");
		h("""
			function gdXf3Inv t
			  put gdBasInv(item 1 to 9 of t) into b
			  return b & "," & gdNeg(gdBasXf(b, item 10 to 12 of t))
			end gdXf3Inv""");
		h("""
			-- Basis.looking_at(dir, up): -Z toward dir
			function gdBasLook d, up
			  if up is empty then put "0,1,0" into up
			  put gdV3Norm(gdNeg(d)) into z
			  put gdV3Cross(up, z) into x
			  if gdV3Len(x) < 0.00001 then put gdV3Cross("1,0,0", z) into x
			  put gdV3Norm(x) into x
			  put gdV3Cross(z, x) into y
			  return x & "," & y & "," & z
			end gdBasLook""");
		h("""
			-- A basis's turn as a quaternion x,y,z,w
			function gdBasQuat b
			  put gdV3Norm(item 1 to 3 of b) into ax
			  put gdV3Norm(item 4 to 6 of b) into ay
			  put gdV3Norm(item 7 to 9 of b) into az
			  put (item 1 of ax) + (item 2 of ay) + (item 3 of az) into tr
			  if tr > 0 then
			    put sqrt(tr + 1) * 2 into s
			    return ((item 3 of ay) - (item 2 of az)) / s & "," & ((item 1 of az) - (item 3 of ax)) / s & "," & ((item 2 of ax) - (item 1 of ay)) / s & "," & s / 4
			  end if
			  return "0,0,0,1"
			end gdBasQuat""");
	}

	/** Vector3: "x,y,z" (a vector of two numbers given to these, in a 3D game a value whose type is not known: the 2D one's) */
	private static void vectors() {
		h("""
			function gdV3Add a, b
			  if item 3 of a is empty and item 3 of b is empty then return gdVAdd(a, b)
			  return ((item 1 of a) + (item 1 of b)) & "," & ((item 2 of a) + (item 2 of b)) & "," & ((item 3 of a) + (item 3 of b))
			end gdV3Add""");
		h("""
			function gdV3Sub a, b
			  if item 3 of a is empty and item 3 of b is empty then return gdVSub(a, b)
			  return ((item 1 of a) - (item 1 of b)) & "," & ((item 2 of a) - (item 2 of b)) & "," & ((item 3 of a) - (item 3 of b))
			end gdV3Sub""");
		h("""
			function gdV3Mul a, b
			  if a contains "," and b contains "," then
			    if item 3 of a is empty and item 3 of b is empty then return gdVMul(a, b)
			    return ((item 1 of a) * (item 1 of b)) & "," & ((item 2 of a) * (item 2 of b)) & "," & ((item 3 of a) * (item 3 of b))
			  end if
			  if a contains "," then
			    if item 3 of a is empty then return gdVMul(a, b)
			    return ((item 1 of a) * b) & "," & ((item 2 of a) * b) & "," & ((item 3 of a) * b)
			  end if
			  if item 3 of b is empty then return gdVMul(a, b)
			  return (a * (item 1 of b)) & "," & (a * (item 2 of b)) & "," & (a * (item 3 of b))
			end gdV3Mul""");
		h("""
			function gdV3Div a, b
			  if item 3 of a is empty then return gdVDiv(a, b)
			  if b contains "," then return ((item 1 of a) / (item 1 of b)) & "," & ((item 2 of a) / (item 2 of b)) & "," & ((item 3 of a) / (item 3 of b))
			  return ((item 1 of a) / b) & "," & ((item 2 of a) / b) & "," & ((item 3 of a) / b)
			end gdV3Div""");
		h("""
			function gdV3Len a
			  return sqrt((item 1 of a) ^ 2 + (item 2 of a) ^ 2 + (item 3 of a) ^ 2)
			end gdV3Len""");
		h("""
			function gdV3Norm a
			  if item 3 of a is empty then return gdVNorm(a)
			  put gdV3Len(a) into n
			  if n = 0 then return "0,0,0"
			  return ((item 1 of a) / n) & "," & ((item 2 of a) / n) & "," & ((item 3 of a) / n)
			end gdV3Norm""");
		h("""
			function gdV3Dot a, b
			  return (item 1 of a) * (item 1 of b) + (item 2 of a) * (item 2 of b) + (item 3 of a) * (item 3 of b)
			end gdV3Dot""");
		h("""
			function gdV3Cross a, b
			  put item 1 of a into ax
			  put item 2 of a into ay
			  put item 3 of a into az
			  put item 1 of b into bx
			  put item 2 of b into by
			  put item 3 of b into bz
			  return (ay * bz - az * by) & "," & (az * bx - ax * bz) & "," & (ax * by - ay * bx)
			end gdV3Cross""");
		h("""
			function gdV3Map v, f
			  if item 3 of v is empty and f is not "trunc" then return gdVMap(v, f)
			  put empty into r
			  repeat with i = 1 to the number of items of v
			    put item i of v into x
			    if f is "trunc" then put trunc(x) into x
			    else if f is "abs" then put abs(x) into x
			    else if f is "floor" then put gdFloor(x) into x
			    else if f is "ceil" then put gdCeil(x) into x
			    else if f is "round" then put round(x) into x
			    else if f is "sign" then put gdSign(x) into x
			    put x into item i of r
			  end repeat
			  return r
			end gdV3Map""");
		h("""
			-- AABB.intersects(b): the boxes (x,y,z,w,h,d) overlap
			function gdAabbMeets a, b
			  repeat with i = 1 to 3
			    if item i of a >= item i of b + item i + 3 of b then return false
			    if item i of b >= item i of a + item i + 3 of a then return false
			  end repeat
			  return true
			end gdAabbMeets""");
		h("""
			-- AABB.has_point(p)
			function gdAabbHas a, p
			  repeat with i = 1 to 3
			    if item i of p < item i of a or item i of p > item i of a + item i + 3 of a then return false
			  end repeat
			  return true
			end gdAabbHas""");
		h("""
			-- AABB.intersects_segment(from, to): where the segment first meets the box, empty (null) when it does not
			function gdAabbSeg a, f, t
			  put 0 into lo
			  put 1 into hi
			  repeat with i = 1 to 3
			    put item i of t - item i of f into d
			    put item i of a into b0
			    put b0 + item i + 3 of a into b1
			    if abs(d) < 0.0000001 then
			      if item i of f < b0 or item i of f > b1 then
			        return empty
			      end if
			    else
			      put (b0 - item i of f) / d into u0
			      put (b1 - item i of f) / d into u1
			      if u0 > u1 then
			        put u0 into sw
			        put u1 into u0
			        put sw into u1
			      end if
			      put max(lo, u0) into lo
			      put min(hi, u1) into hi
			      if lo > hi then return empty
			    end if
			  end repeat
			  return gdV3Lerp(f, t, lo)
			end gdAabbSeg""");
		h("""
			-- AABB.grow(by)
			function gdAabbGrow a, g
			  return item 1 of a - g & "," & item 2 of a - g & "," & item 3 of a - g & "," & item 4 of a + 2 * g & "," & item 5 of a + 2 * g & "," & item 6 of a + 2 * g
			end gdAabbGrow""");
		h("""
			function gdV3Lerp a, b, t
			  if item 3 of a is empty then return gdVLerp(a, b, t)
			  return ((item 1 of a) + ((item 1 of b) - (item 1 of a)) * t) & "," & ((item 2 of a) + ((item 2 of b) - (item 2 of a)) * t) & "," & ((item 3 of a) + ((item 3 of b) - (item 3 of a)) * t)
			end gdV3Lerp""");
		h("""
			function gdV3Limit a, n
			  put gdV3Len(a) into l
			  if l <= n or l = 0 then return a
			  return gdV3Mul(a, n / l)
			end gdV3Limit""");
		h("""
			-- Vector3.move_toward(to, d): d nearer to, not past it
			function gdV3Toward a, b, d
			  put gdV3Sub(b, a) into v
			  put gdV3Len(v) into l
			  if l <= d or l < 0.00001 then return b
			  return gdV3Add(a, gdV3Mul(v, d / l))
			end gdV3Toward""");
		h("""
			function gdV3Clamp v, lo, hi
			  if item 3 of v is empty then return gdVClamp(v, lo, hi)
			  put empty into r
			  repeat with i = 1 to 3
			    put max(item i of lo, min(item i of hi, item i of v)) into item i of r
			  end repeat
			  return r
			end gdV3Clamp""");
		h("""
			-- Vector3.rotated(axis, angle): turned round the axis (a unit vector) by the angle (radians, Rodrigues)
			function gdV3Rot v, k, a
			  put cos(a) into c
			  put sin(a) into s
			  put gdV3Cross(k, v) into kv
			  put gdV3Dot(k, v) * (1 - c) into d
			  return gdV3Add(gdV3Add(gdV3Mul(v, c), gdV3Mul(kv, s)), gdV3Mul(k, d))
			end gdV3Rot""");
		h("""
			function gdV3Angle a, b
			  return gdAtan2(gdV3Len(gdV3Cross(a, b)), gdV3Dot(a, b))
			end gdV3Angle""");
		h("""
			function gdV3SAngle a, b, axis
			  put gdV3Cross(a, b) into c
			  put gdAtan2(gdV3Len(c), gdV3Dot(a, b)) into r
			  if gdV3Dot(c, axis) < 0 then return 0 - r
			  return r
			end gdV3SAngle""");
		h("""
			function gdV3Snap v, st
			  put empty into r
			  repeat with i = 1 to the number of items of v
			    if st contains "," then put item i of st into s
			    else put st into s
			    if s = 0 then put item i of v into item i of r
			    else put round((item i of v) / s) * s into item i of r
			  end repeat
			  return r
			end gdV3Snap""");
		h("""
			-- The axis (0, 1, 2) with the largest (d 1) or the smallest (d -1) number
			function gdV3Axis v, d
			  put 0 into best
			  repeat with i = 2 to 3
			    if d * (item i of v) > d * (item (best + 1) of v) then put i - 1 into best
			  end repeat
			  return best
			end gdV3Axis""");
	}

	/**
	 * The bodies (§13.4): a body's CollisionShape3D is a model3D of the card's 3D space with HyperZebra's physics (static, or
	 * kinematic for a CharacterBody3D or an AnimatableBody3D) and its collider; move_and_slide() sweeps the body's shapes as balls
	 * with sphereCastBody3D and slides along what they meet; intersect_ray() is rayCastBody3D. The bodies are not moved by
	 * HyperZebra's physics (no dynamic ones): only the scripts move them, as Godot's kinematic bodies.
	 */
	private static void bodies() {
		h("""
			-- A body's shape as a collider: its kind (static; kinematic for one a script moves), its shape (box, sphere, capsule; a
			-- cylinder as a box; triangles: an unseen mesh), its groups from the body's collision_layer and collision_mask
			on gd3ApplyShape n, ni
			  global gdObjects
			  put gdObjects[n]["@parent"] into b
			  put gdObjects[n]["shape"] into s
			  put gdObjects[b]["@class"] into bc
			  -- (the scale of the shape, the body and the nodes over it: the node3D's collider takes it, as it is drawn)
			  put s & "|" & gdObjects[s]["@rev"] & "|" & gdObjects[n]["disabled"] & "|" & gdObjects[b]["collision_layer"] & "|" & gdObjects[b]["collision_mask"] into key
			  if key is gdObjects[n]["@w:shape"] then exit gd3ApplyShape
			  put key into gdObjects[n]["@w:shape"]
			  put gdObjects[s]["@class"] into sc
			  if s is empty or gdObjects[n]["disabled"] is true or sc is empty then
			    set the physics of node3D id ni to none
			    exit gd3ApplyShape
			  end if
			  put empty into cl
			  if sc is "BoxShape3D" then
			    put gdObjects[s]["size"] into z
			    put "box" && (item 1 of z) / 2 & "," & (item 2 of z) / 2 & "," & (item 3 of z) / 2 into cl
			  else if sc is "SphereShape3D" then
			    put "sphere" && gdObjects[s]["radius"] into cl
			  else if sc is "CapsuleShape3D" then
			    put gdObjects[s]["radius"] into r
			    put "capsule" && r & "," & max(0, gdObjects[s]["height"] / 2 - r) into cl
			  else if sc is "CylinderShape3D" then
			    put gdObjects[s]["radius"] into r
			    put "box" && r & "," & gdObjects[s]["height"] / 2 & "," & r into cl
			  else if sc is "WorldBoundaryShape3D" then
			    put "box 1000,1,1000 at 0,-1,0" into cl
			  else if sc is "ConcavePolygonShape3D" or sc is "ConvexPolygonShape3D" then
			    -- (the triangles, Godot's turned as the meshes' (§13.3), on the object unseen: not drawn over, not clicked)
			    if sc is "ConcavePolygonShape3D" then put gdObjects[s]["faces"] into fs
			    else put gdObjects[s]["points"] into fs
			    if fs is not an array then
			      set the physics of node3D id ni to none
			      exit gd3ApplyShape
			    end if
			    put the number of elements of fs into nv
			    put empty into vs
			    put empty into ts
			    repeat with i = 0 to nv - 1
			      put fs[i] & return after vs
			    end repeat
			    if sc is "ConcavePolygonShape3D" then
			      put 1 into i
			      repeat while i <= nv - 2
			        put i & "," & i + 2 & "," & i + 1 & return after ts
			        add 3 to i
			      end repeat
			      put "mesh" into cl
			    else
			      repeat with i = 2 to nv - 1
			        put 1 & "," & i & "," & i + 1 & return after ts
			      end repeat
			      put "hull" into cl
			    end if
			    set the alpha of node3D id ni to 0
			    set the castsShadow of node3D id ni to false
			    set the pickable of node3D id ni to false
			    set the vertices of node3D id ni to vs
			    set the triangles of node3D id ni to ts
			  end if
			  if cl is empty then
			    set the physics of node3D id ni to none
			    exit gd3ApplyShape
			  end if
			  if bc is "CharacterBody3D" or bc is "AnimatableBody3D" then set the physics of node3D id ni to kinematic
			  else set the physics of node3D id ni to static
			  set the collider of node3D id ni to cl
			  put gd3Bits(gdObjects[b]["collision_layer"]) into g
			  if g is empty then put 32 into g
			  set the collisionGroup of node3D id ni to item 1 of g
			  put gd3Bits(gdObjects[b]["collision_mask"]) into g
			  if g is empty then put "none" into g
			  set the collidesWith of node3D id ni to g
			end gd3ApplyShape""");
		h("""
			-- A PathFollow3D's place on its Path3D's curve (§9.6.1): progress along it (or progress_ratio of its length), h_offset to
			-- its side and v_offset up; turned about the up axis to look along it (-Z forward, +Z with use_model_front) unless
			-- rotation_mode is 0 (not tilted up or down: ROTATION_XYZ turns as ROTATION_Y)
			on gd3PathPlace n
			  global gdObjects
			  put gdObjects[n]["@parent"] into p
			  if char 1 of p is not "@" or gdObjects[p]["@class"] is not "Path3D" then exit gd3PathPlace
			  put gdObjects[p]["curve"] into cv
			  if cv is empty then exit gd3PathPlace
			  put gdObjects[cv]["@pts"] into pts
			  replace "|" with return in pts
			  if pts is empty then exit gd3PathPlace
			  put 0 into total
			  put empty into prev
			  repeat for each line q in pts
			    if prev is not empty then add gdV3Len(gdV3Sub(q, prev)) to total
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
			  put "0,0,-1" into dir
			  put empty into prev
			  put 0 into acc
			  repeat for each line q in pts
			    if prev is not empty then
			      put gdV3Sub(q, prev) into sg
			      put gdV3Len(sg) into sl
			      if sl > 0 then
			        put gdV3Mul(sg, 1 / sl) into dir
			        if acc + sl >= d then
			          put gdV3Add(prev, gdV3Mul(sg, (d - acc) / sl)) into pt
			          exit repeat
			        end if
			        add sl to acc
			        put q into pt
			      end if
			    end if
			    put q into prev
			  end repeat
			  put sqrt((item 1 of dir) ^ 2 + (item 3 of dir) ^ 2) into hl
			  put "1,0,0" into rt
			  if hl > 0 then put (0 - item 3 of dir) / hl & ",0," & (item 1 of dir) / hl into rt
			  put gdV3Add(pt, gdV3Mul(rt, gdObjects[n]["h_offset"] + 0)) into pt
			  add gdObjects[n]["v_offset"] + 0 to item 2 of pt
			  gd3Set n, "position", pt
			  -- (rotation_mode 1 turns about the up axis only; 2-4 tilt the front up and down the slope too. Tilts are not kept)
			  put gdObjects[n]["rotation_mode"] into rm
			  if rm is not 0 and (hl > 0 or item 2 of dir is not 0) then
			    put item 2 of gdObjects[n]["rotation"] into yaw
			    if hl > 0 then
			      if gdObjects[n]["use_model_front"] is true then put gdAtan2(item 1 of dir, item 3 of dir) into yaw
			      else put gdAtan2(0 - item 1 of dir, 0 - item 3 of dir) into yaw
			    end if
			    if yaw is empty then put 0 into yaw
			    put 0 into pit
			    if rm >= 2 then put gdAtan2(item 2 of dir, hl) into pit
			    if gdObjects[n]["use_model_front"] is true then put 0 - pit into pit
			    gd3Set n, "rotation", pit & "," & yaw & ",0"
			  end if
			end gd3PathPlace""");
		h("""
			-- The bits of a collision layer or mask as HyperZebra's groups: "1,3" for 5 (empty: none)
			function gd3Bits m
			  if m is empty then put 1 into m
			  put empty into r
			  repeat with i = 1 to 32
			    if m mod 2 = 1 then put i & "," after r
			    put m div 2 into m
			    if m = 0 then exit repeat
			  end repeat
			  if r is not empty then delete last char of r
			  return r
			end gd3Bits""");
		h("""
			-- Godot's 3D areas (GODOT-INTEROP-SPEC-ja.md §9.6.1), each step after the bodies moved: the bodies and the other areas
			-- that entered and left them told, by their signals (those connected)
			on gd3AreaStep
			  global gdObjects, gd3Areas
			  if gd3Areas is empty then exit gd3AreaStep
			  put empty into keep
			  put gd3Areas into ars
			  repeat for each line ar in ars
			    if ar is empty or gdObjects[ar]["@class"] is not "Area3D" then next repeat
			    put ar & return after keep
			    repeat for each item kind in "bodies,areas"
			      if kind is "bodies" then put "body" into s
			      else put "area" into s
			      if gdObjects[ar]["@sig/" & s & "_entered"] is not an array and gdObjects[ar]["@sig/" & s & "_exited"] is not an array then next repeat
			      put empty into now
			      if gdNInTree(ar) and gdObjects[ar]["monitoring"] is not false then put gd3AreaOverlaps(ar, kind) into now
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
			  put keep into gd3Areas
			end gd3AreaStep""");
		h("""
			-- An area's or a body's shapes in the world, turned and scaled with it, the nodes over it and the shape: a line each,
			-- "sphere cx,cy,cz,r" or
			-- "box cx,cy,cz,ux,uy,uz,vx,vy,vz,wx,wy,wz" (its centre and its three half axes; a capsule, a cylinder as the box round
			-- them). (An area's shapes have no 3D objects, gd3Make: they stop nothing.)
			function gd3AreaBoxes n
			  global gdObjects
			  put empty into out
			  put empty into t
			  repeat for each line c in gdObjects[n]["@kids"]
			    if gdObjects[c]["@class"] is not "CollisionShape3D" or gdObjects[c]["disabled"] is true then next repeat
			    put gdObjects[c]["shape"] into s
			    put gdObjects[s]["@class"] into sc
			    if t is empty then
			      put gdObjects[n]["scale"] into k
			      if k is empty then put "1,1,1" into k
			      put gdBasMake(gd3Global(n, "global_rotation"), gdV3Mul(k, gd3ParentScale(n))) & "," & gd3Global(n, "global_position") into t
			    end if
			    put gdObjects[c]["rotation"] into rt
			    if rt is empty then put "0,0,0" into rt
			    put gdObjects[c]["position"] into ps
			    if ps is empty then put "0,0,0" into ps
			    put gdXf3Mul(t, gdBasMake(rt, gdObjects[c]["scale"]) & "," & ps) into m
			    put item 10 to 12 of m into p
			    if sc is "SphereShape3D" then
			      put max(gdV3Len(item 1 to 3 of m), gdV3Len(item 4 to 6 of m), gdV3Len(item 7 to 9 of m)) into k
			      put "sphere" && p & "," & gdObjects[s]["radius"] * k & return after out
			      next repeat
			    end if
			    if sc is "BoxShape3D" then
			      put gdObjects[s]["size"] into z
			      put (item 1 of z) / 2 & "," & (item 2 of z) / 2 & "," & (item 3 of z) / 2 into h
			    else if sc is "CapsuleShape3D" or sc is "CylinderShape3D" then
			      put gdObjects[s]["radius"] into r
			      put r & "," & gdObjects[s]["height"] / 2 & "," & r into h
			    else
			      next repeat
			    end if
			    put "box" && p & "," & gdV3Mul(item 1 to 3 of m, item 1 of h) & "," & gdV3Mul(item 4 to 6 of m, item 2 of h) & "," & gdV3Mul(item 7 to 9 of m, item 3 of h) & return after out
			  end repeat
			  return out
			end gd3AreaBoxes""");
		h("""
			-- The bodies ("bodies") or the other areas ("areas") in an area now, a line each: the bodies its shapes touch (found by
			-- the box round a turned box, then by their own shapes, gd3BodyInBox), the areas whose shapes meet its
			function gd3AreaOverlaps n, kind
			  global gdObjects, gd3Of, gd3Areas
			  put gd3Bits(gdObjects[n]["collision_mask"]) into mk
			  if mk is empty then return empty
			  put gd3AreaBoxes(n) into bs
			  put empty into r
			  if kind is "bodies" then
			    repeat for each line b in bs
			      put word 2 of b into z
			      if word 1 of b is "sphere" then
			        put bodiesNear3D(item 1 of z, item 2 of z, item 3 of z, item 4 of z, "", mk) into ids
			      else
			        -- (the box round the turned box)
			        put empty into e
			        repeat with i = 1 to 3
			          put abs(item (3 + i) of z) + abs(item (6 + i) of z) + abs(item (9 + i) of z) into item i of e
			        end repeat
			        put bodiesIn3D(item 1 of z - item 1 of e, item 2 of z - item 2 of e, item 3 of z - item 3 of e, item 1 of z + item 1 of e, item 2 of z + item 2 of e, item 3 of z + item 3 of e, "", mk) into ids
			      end if
			      repeat for each line lid in ids
			        put gd3Of[word 4 of lid] into o
			        if o is empty then next repeat
			        if gdObjects[o]["@class"] is "CollisionShape3D" then put gdObjects[o]["@parent"] into o
			        if o is empty or o is n or not (gdObjects[o]["@class"] contains "Body3D") then next repeat
			        if o is among the lines of r then next repeat
			        if not gdNInTree(o) then next repeat
			        if word 1 of b is "box" then
			          if not gd3BodyInBox(o, z) then next repeat
			        end if
			        put o & return after r
			      end repeat
			    end repeat
			  else
			    repeat for each line o in gd3Areas
			      if o is empty or o is n or gdObjects[o]["@class"] is not "Area3D" then next repeat
			      if gdObjects[o]["monitorable"] is false or not gdNInTree(o) then next repeat
			      if not gdBitsMeet(gdObjects[o]["collision_layer"], gdObjects[n]["collision_mask"]) then next repeat
			      if o is among the lines of r then next repeat
			      put gd3AreaBoxes(o) into os
			      put false into meet
			      repeat for each line b in bs
			        repeat for each line c in os
			          if gd3ShapesMeet(b, c) then put true into meet
			        end repeat
			      end repeat
			      if meet then put o & return after r
			    end repeat
			  end if
			  if r is not empty then delete last char of r
			  return r
			end gd3AreaOverlaps""");
		h("""
			-- Whether a body is in a turned box "cx,cy,cz,ux,uy,uz,vx,vy,vz,wx,wy,wz": one of its shapes meets it (gd3AreaBoxes:
			-- a box turned, a ball, a capsule or a cylinder as the box round it); with no shapes, true (the box round the box found it)
			function gd3BodyInBox o, bx
			  put gd3AreaBoxes(o) into bs
			  if bs is empty then return true
			  repeat for each line g in bs
			    if g is empty then next repeat
			    if gd3ShapesMeet(g, "box" && bx) then return true
			  end repeat
			  return false
			end gd3BodyInBox""");
		h("""
			-- The scale of the 3D nodes over a node (its parent's times its parent's…), for the shapes the scripts work out
			-- (gd3BodyBalls, gd3AreaBoxes; the node3Ds' colliders take theirs themselves)
			function gd3ParentScale n
			  global gdObjects
			  put "1,1,1" into s
			  put gdObjects[n]["@parent"] into p
			  repeat 64 times
			    if p is empty or char 1 of p is not "@" or gdObjects[p]["@class"] is empty then exit repeat
			    if gdObjects[p]["@3d"] is true and gdObjects[p]["scale"] is not empty then put gdV3Mul(s, gdObjects[p]["scale"]) into s
			    put gdObjects[p]["@parent"] into p
			  end repeat
			  return s
			end gd3ParentScale""");
		h("""
			-- Whether a ball (its centre, its radius) touches a turned box "cx,cy,cz,ux,uy,uz,vx,vy,vz,wx,wy,wz"
			function gd3BallInBox pt, rad, bx
			  put gdV3Sub(pt, item 1 to 3 of bx) into d
			  put 0 into sq
			  repeat with k = 0 to 2
			    put item (4 + 3 * k) to (6 + 3 * k) of bx into ax
			    put gdV3Len(ax) into hl
			    if hl <= 0 then next repeat
			    put abs(gdV3Dot(d, ax)) / hl - hl into o
			    if o > 0 then add o * o to sq
			  end repeat
			  return sq <= rad * rad
			end gd3BallInBox""");
		h("""
			-- Two shapes of gd3AreaBoxes meet: balls by their distance, a ball and a box by gd3BallInBox, two boxes when no axis
			-- parts them (their six axes and the nine crosses of them)
			function gd3ShapesMeet sp, sq
			  put word 2 of sp into pa
			  put word 2 of sq into qb
			  if word 1 of sp is "sphere" and word 1 of sq is "sphere" then return gdV3Len(gdV3Sub(item 1 to 3 of pa, item 1 to 3 of qb)) <= item 4 of pa + item 4 of qb
			  if word 1 of sp is "sphere" then return gd3BallInBox(item 1 to 3 of pa, item 4 of pa, qb)
			  if word 1 of sq is "sphere" then return gd3BallInBox(item 1 to 3 of qb, item 4 of qb, pa)
			  put gdV3Sub(item 1 to 3 of qb, item 1 to 3 of pa) into d
			  put empty into axes
			  repeat with i = 0 to 2
			    put item (4 + 3 * i) to (6 + 3 * i) of pa & return after axes
			    put item (4 + 3 * i) to (6 + 3 * i) of qb & return after axes
			  end repeat
			  repeat with i = 0 to 2
			    repeat with j = 0 to 2
			      put item (4 + 3 * i) to (6 + 3 * i) of pa into u
			      put item (4 + 3 * j) to (6 + 3 * j) of qb into v
			      put gdV3Cross(u, v) into c
			      if gdV3Len(c) > 0.0001 * gdV3Len(u) * gdV3Len(v) then put c & return after axes
			    end repeat
			  end repeat
			  repeat for each line ln in axes
			    if ln is empty then next repeat
			    put 0 into ra
			    put 0 into rb
			    repeat with k = 0 to 2
			      -- (put first: add's own "to" would be taken from the chunk's)
			      put abs(gdV3Dot(item (4 + 3 * k) to (6 + 3 * k) of pa, ln)) into ea
			      put abs(gdV3Dot(item (4 + 3 * k) to (6 + 3 * k) of qb, ln)) into eb
			      add ea to ra
			      add eb to rb
			    end repeat
			    if abs(gdV3Dot(d, ln)) > ra + rb then return false
			  end repeat
			  return true
			end gd3ShapesMeet""");
		h("""
			-- A body's shapes as balls swept (§13.4): a line "r,x,y,z" each (where from the body's place in the world): a sphere, a
			-- capsule's or a cylinder's and a box's balls up their height (a box's as wide as it is narrow)
			function gd3BodyBalls n, w
			  global gdObjects
			  put empty into out
			  repeat for each line c in gdObjects[n]["@kids"]
			    if gdObjects[c]["@class"] is not "CollisionShape3D" or gdObjects[c]["disabled"] is true then next repeat
			    put gdObjects[c]["shape"] into s
			    put gdObjects[s]["@class"] into sc
			    put gdV3Sub(gd3Global(c, "global_position"), w) into o
			    -- (the shape's scale and the nodes' over it)
			    put gdObjects[c]["scale"] into k
			    if k is empty then put "1,1,1" into k
			    put gdV3Mul(k, gd3ParentScale(c)) into k
			    put abs(item 1 of k) into kx
			    put abs(item 2 of k) into ky
			    put abs(item 3 of k) into kz
			    if sc is "SphereShape3D" then
			      put gdObjects[s]["radius"] * max(kx, ky, kz) & "," & o & return after out
			      next repeat
			    end if
			    if sc is "BoxShape3D" then
			      put gdObjects[s]["size"] into z
			      put min((item 1 of z) * kx, (item 3 of z) * kz, (item 2 of z) * ky) / 2 into r
			      put (item 2 of z) * ky / 2 - r into hh
			    else if sc is "CapsuleShape3D" or sc is "CylinderShape3D" then
			      put gdObjects[s]["radius"] * max(kx, kz) into r
			      put max(0, gdObjects[s]["height"] * ky / 2 - r) into hh
			    else
			      next repeat
			    end if
			    if r <= 0 then next repeat
			    put max(1, gdCeil(2 * hh / r)) into k
			    repeat with i = 0 to k
			      put r & "," & item 1 of o & "," & (item 2 of o) - hh + 2 * hh * i / k & "," & item 3 of o & return after out
			    end repeat
			  end repeat
			  return out
			end gd3BodyBalls""");
		h("""
			-- The balls moved from w by m: the first thing met, "distance,nx,ny,nz,x,y,z,object id" (empty: none)
			function gd3Sweep balls, w, m, mk
			  put empty into best
			  repeat for each line b in balls
			    put sphereCastBody3D(item 1 of b, item 1 of w + item 2 of b, item 2 of w + item 3 of b, item 3 of w + item 4 of b, item 1 of m, item 2 of m, item 3 of m, "", mk) into h
			    if h is empty then next repeat
			    if best is not empty and item 4 of h >= item 1 of best then next repeat
			    put item 8 to (the number of items of h) of h into lid
			    put item 4 of h & "," & item 5 to 7 of h & "," & item 1 to 3 of h & "," & word 4 of lid into best
			  end repeat
			  return best
			end gd3Sweep""");
		h("""
			-- move_and_slide() of a 3D body (§13.4): by velocity × the step's time, slid along what its shapes meet (4 times at most),
			-- the speed into it gone; on the floor (up within floor_max_angle), a wall, the ceiling, the collisions kept as the 2D
			-- one's; on the floor before and not going up, kept to it within floor_snap_length
			on gd3BodyMove n
			  global gdObjects, gdDt, gd3Of
			  put gdDt into dt
			  if dt is not a number then put 1 / 60 into dt
			  put gdObjects[n]["velocity"] into v
			  if v is empty then put "0,0,0" into v
			  put gd3Global(n, "global_position") into w0
			  put w0 into w
			  put gd3BodyBalls(n, w0) into balls
			  put gd3Bits(gdObjects[n]["collision_mask"]) into mk
			  if mk is empty then put "none" into mk
			  put gdObjects[n]["@floor"] is true into was
			  put gdObjects[n]["floor_max_angle"] into fa
			  if fa is empty then put 0.785398 into fa
			  put cos(fa) - 0.01 into cm
			  put false into fl
			  put false into wl
			  put false into cl
			  put empty into wn
			  put empty into hits
			  put 0 into hn
			  -- (sunk a little into a floor, as a body placed on the ground starts: put back onto it first, as Godot's physics
			  -- does; a sweep from inside meets nothing)
			  if balls is not empty then
			    put gd3Sweep(balls, gdV3Add(w, "0,0.3,0"), "0,-0.3,0", mk) into h
			    if h is not empty and item 3 of h >= cm and item 1 of h < 0.3 then put gdV3Add(w, "0," & 0.302 - item 1 of h & ",0") into w
			  end if
			  put gdV3Mul(v, dt) into m
			  if balls is not empty then
			    repeat 4 times
			      put gdV3Len(m) into len
			      if len < 0.00001 then exit repeat
			      put gd3Sweep(balls, w, m, mk) into h
			      if h is empty then
			        put gdV3Add(w, m) into w
			        exit repeat
			      end if
			      put max(0, item 1 of h - 0.002) into d
			      put gdV3Mul(m, d / len) into st
			      put gdV3Add(w, st) into w
			      put gdV3Sub(m, st) into m
			      put item 2 to 4 of h into nm
			      put gdV3Dot(m, nm) into k
			      if k < 0 then put gdV3Sub(m, gdV3Mul(nm, k)) into m
			      put gdV3Dot(v, nm) into k
			      if k < 0 then put gdV3Sub(v, gdV3Mul(nm, k)) into v
			      if item 2 of nm >= cm then put true into fl
			      else if item 2 of nm <= -cm then put true into cl
			      else
			        put true into wl
			        put nm into wn
			      end if
			      add 1 to hn
			      put gd3Of[item 8 of h] into o
			      if o is not empty then put gdObjects[o]["@parent"] into o
			      put gdBodyHit(n, hn, nm, o) into hk
			      put item 5 to 7 of h into gdObjects[hk]["position"]
			      put hk & return after hits
			    end repeat
			    -- (kept on the floor it was on)
			    if not fl and was and item 2 of v <= 0 then
			      put gdObjects[n]["floor_snap_length"] into sn
			      if sn is empty then put 0.1 into sn
			      put gd3Sweep(balls, w, "0," & -sn & ",0", mk) into h
			      if h is not empty and item 3 of h >= cm then
			        put gdV3Add(w, "0," & -max(0, item 1 of h - 0.002) & ",0") into w
			        put true into fl
			      end if
			    end if
			  end if
			  if w is not w0 then gd3SetGlobal n, "global_position", w
			  put v into gdObjects[n]["velocity"]
			  put fl into gdObjects[n]["@floor"]
			  put wl into gdObjects[n]["@wall"]
			  put cl into gdObjects[n]["@ceiling"]
			  put wn into gdObjects[n]["@wallNormal"]
			  put hits into gdObjects[n]["@hits"]
			  put gdV3Sub(w, w0) into gdObjects[n]["@moved"]
			end gd3BodyMove""");
		h("""
			-- PhysicsRayQueryParameters3D.create(from, to, mask): a query (one of 16 used in turn: made each frame, not kept)
			function gd3RayQuery f, t, mk
			  global gdObjects, gd3Queries, gd3QueryNext
			  if mk is empty then put 4294967295 into mk
			  put gd3QueryNext mod 16 + 1 into gd3QueryNext
			  put gd3Queries[gd3QueryNext] into q
			  if q is empty then
			    put gdUiNew("PhysicsRayQueryParameters3D") into q
			    put q into gd3Queries[gd3QueryNext]
			  end if
			  put f into gdObjects[q]["from"]
			  put t into gdObjects[q]["to"]
			  put mk into gdObjects[q]["collision_mask"]
			  return q
			end gd3RayQuery""");
		h("""
			-- intersect_ray(query): the first body on the line, a Dictionary (position, normal, collider, collider_id, shape); an empty
			-- one when none (one of 32 used in turn)
			function gd3Ray q
			  global gdObjects, gd3Of, gd3Hits, gd3HitNext
			  put gd3HitNext mod 32 + 1 into gd3HitNext
			  put gd3Hits[gd3HitNext] into d
			  if d is empty then
			    put gdDict() into d
			    put d into gd3Hits[gd3HitNext]
			  else
			    put empty into gdObjects[d]
			    put "Dict" into gdObjects[d]["@class"]
			  end if
			  put gdObjects[q]["from"] into f
			  put gd3Bits(gdObjects[q]["collision_mask"]) into mk
			  if mk is empty then return d
			  put gdV3Sub(gdObjects[q]["to"], f) into dv
			  put rayCastBody3D(item 1 of f, item 2 of f, item 3 of f, item 1 of dv, item 2 of dv, item 3 of dv, "", mk) into h
			  if h is empty then return d
			  put item 8 to (the number of items of h) of h into lid
			  put gd3Of[word 4 of lid] into o
			  if o is not empty then put gdObjects[o]["@parent"] into o
			  put item 1 to 3 of h into gdObjects[d]["position"]
			  put item 5 to 7 of h into gdObjects[d]["normal"]
			  put o into gdObjects[d]["collider"]
			  put o into gdObjects[d]["collider_id"]
			  put 0 into gdObjects[d]["shape"]
			  return d
			end gd3Ray""");
	}

}

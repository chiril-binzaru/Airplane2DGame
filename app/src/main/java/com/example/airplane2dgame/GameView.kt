package com.example.airplane2dgame

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.*
import kotlin.random.Random

class GameView(context: Context, private val difficulty: Int) :
    SurfaceView(context), Runnable, SurfaceHolder.Callback {

    // ─── State ───────────────────────────────────────────────────────────
    enum class State { RUNNING, GAME_OVER, VICTORY }
    private val totalDistance = 8000f
    private var state = State.RUNNING

    // ─── Thread ──────────────────────────────────────────────────────────
    private var thread: Thread? = null
    @Volatile private var isPlaying = false
    private var initialized = false

    // ─── Screen ──────────────────────────────────────────────────────────
    private var W = 1f
    private var H = 1f
    private val GROUND = 90f

    // ─── Difficulty config ───────────────────────────────────────────────
    private data class Cfg(
        val spawnEvery: Int,       // кадров между спавном врагов
        val maxEnemies: Int,       // макс. врагов на экране одновременно
        val eSpeed: Float,
        val eBulletSpd: Float,
        val enemyFireCooldown: Int, // мин. кадров между выстрелами врага
        val turretFireCooldown: Int,// мин. кадров между выстрелами турели
        val playerHp: Int,
        val bgSpeed: Float,
        val fireRate: Int
    )
    private val cfg = when (difficulty) {
        0    -> Cfg(spawnEvery = 210, maxEnemies = 3,  eSpeed = 2f,  eBulletSpd = 3.5f, enemyFireCooldown = 150, turretFireCooldown = 200, playerHp = 8, bgSpeed = 1.5f, fireRate = 18)
        1    -> Cfg(spawnEvery = 150, maxEnemies = 4,  eSpeed = 4f,  eBulletSpd = 5.5f, enemyFireCooldown = 110, turretFireCooldown = 150, playerHp = 8, bgSpeed = 2.5f, fireRate = 20)
        2    -> Cfg(spawnEvery = 100, maxEnemies = 6,  eSpeed = 6f,  eBulletSpd = 8f,   enemyFireCooldown = 80,  turretFireCooldown = 110, playerHp = 8, bgSpeed = 3.5f, fireRate = 24)
        else -> Cfg(spawnEvery = 55,  maxEnemies = 10, eSpeed = 9f,  eBulletSpd = 11f,  enemyFireCooldown = 50,  turretFireCooldown = 70,  playerHp = 8, bgSpeed = 5f,   fireRate = 28)
    }

    // ─── Game object classes ─────────────────────────────────────────────
    private inner class Bullet(var x: Float, var y: Float, val vx: Float, val vy: Float, val friendly: Boolean)

    private inner class Enemy(
        var x: Float, var y: Float,
        var hp: Int, val maxHp: Int,
        var fireTimer: Int,
        val heavy: Boolean
    )

    private inner class Turret(
        var x: Float,
        var angle: Float = (-PI / 2).toFloat(),
        var fireTimer: Int = Random.nextInt(100, 180)
    )

    private inner class Explosion(var x: Float, var y: Float, var r: Float = 10f, var alpha: Int = 255)

    private inner class Cloud(var x: Float, val y: Float, val r: Float)

    private inner class TerrainObj(var x: Float, val type: Int) // 0=tree 1=building 2=bush

    // ─── Lists ───────────────────────────────────────────────────────────
    private val bullets    = mutableListOf<Bullet>()
    private val enemies    = mutableListOf<Enemy>()
    private val turrets    = mutableListOf<Turret>()
    private val explosions = mutableListOf<Explosion>()
    private val clouds     = mutableListOf<Cloud>()
    private val terrain    = mutableListOf<TerrainObj>()

    // ─── Player ──────────────────────────────────────────────────────────
    private var px = 0f
    private var py = 0f
    private var pyTarget = 0f
    private var playerHp = cfg.playerHp
    private var playerInv = 0   // invincibility frames after hit
    private var fireTimer = 0

    // ─── Misc ────────────────────────────────────────────────────────────
    private var kills = 0
    private var frame = 0
    private var distanceTraveled = 0f
    private var isTouching = false
    private var lastTouchY = 0f
    private var touchDeltaY = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    // ─── Init ────────────────────────────────────────────────────────────
    init {
        holder.addCallback(this)
        isFocusable = true
    }

    // ─── SurfaceHolder.Callback ──────────────────────────────────────────
    override fun surfaceCreated(holder: SurfaceHolder) {}

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        W = width.toFloat()
        H = height.toFloat()
        if (!initialized) {
            initialized = true
            resetGame()
        }
        if (!isPlaying) resume()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        pause()
    }

    // ─── Reset ───────────────────────────────────────────────────────────
    private fun resetGame() {
        px = W * 0.22f
        py = H * 0.5f
        pyTarget = H * 0.5f
        playerHp = cfg.playerHp
        playerInv = 0
        fireTimer = 0
        kills = 0
        frame = 0
        distanceTraveled = 0f
        isTouching = false
        touchDeltaY = 0f
        state = State.RUNNING

        bullets.clear(); enemies.clear(); turrets.clear()
        explosions.clear(); clouds.clear(); terrain.clear()

        repeat(6) {
            clouds.add(Cloud(
                Random.nextFloat() * W,
                Random.nextFloat() * (H * 0.55f),
                30f + Random.nextFloat() * 50f
            ))
        }
        for (i in 0..10) {
            terrain.add(TerrainObj(i * (W / 5f) + Random.nextFloat() * 80f, Random.nextInt(3)))
        }
        for (i in 1..3) {
            turrets.add(Turret(W * (0.4f + i * 0.2f)))
        }
    }

    // ─── Game Loop ───────────────────────────────────────────────────────
    override fun run() {
        while (isPlaying) {
            val t0 = System.currentTimeMillis()
            if (state == State.RUNNING) update()
            renderFrame()
            val sleep = 16L - (System.currentTimeMillis() - t0)
            if (sleep > 0) try { Thread.sleep(sleep) } catch (_: InterruptedException) { break }
        }
    }

    // ─── Update ──────────────────────────────────────────────────────────
    private fun update() {
        if (H < 100f) return  // Dimensions not ready yet
        frame++
        distanceTraveled = (distanceTraveled + cfg.bgSpeed).coerceAtMost(totalDistance)
        if (distanceTraveled >= totalDistance) {
            state = State.VICTORY
            return
        }

        // Player Y movement (relative control)
        if (isTouching) {
            pyTarget += touchDeltaY
            touchDeltaY = 0f
        }
        pyTarget = pyTarget.coerceIn(40f, H - GROUND - 40f)
        py += (pyTarget - py) * 0.15f
        py = py.coerceIn(40f, H - GROUND - 40f)
        if (playerInv > 0) playerInv--

        // Player auto-fire
        if (++fireTimer >= cfg.fireRate) {
            fireTimer = 0
            bullets.add(Bullet(px + 62f, py, 22f, 0f, true))
        }

        // Clouds
        clouds.forEach { it.x -= cfg.bgSpeed * 0.4f }
        clouds.removeAll { it.x < -120f }
        if (clouds.size < 6) {
            clouds.add(Cloud(W + 60f, Random.nextFloat() * H * 0.55f, 30f + Random.nextFloat() * 50f))
        }

        // Terrain
        terrain.forEach { it.x -= cfg.bgSpeed }
        terrain.removeAll { it.x < -120f }
        if (terrain.size < 8) {
            terrain.add(TerrainObj(W + Random.nextFloat() * 200f, Random.nextInt(3)))
        }

        // Spawn enemy planes
        if (frame % cfg.spawnEvery == 0 && enemies.size < cfg.maxEnemies) {
            val y = 60f + Random.nextFloat() * (H - GROUND - 120f)
            val heavy = difficulty >= 2 && Random.nextFloat() < 0.35f
            val hp = if (heavy) 3 else 1
            enemies.add(Enemy(W + 80f, y, hp, hp, Random.nextInt(cfg.enemyFireCooldown, cfg.enemyFireCooldown + 60), heavy))
        }

        // Spawn turrets
        if (frame % (cfg.spawnEvery * 2) == 0) {
            turrets.add(Turret(W + 40f))
        }

        // Update enemies
        val newBullets = mutableListOf<Bullet>()
        enemies.forEach { e ->
            e.x -= cfg.eSpeed
            if (--e.fireTimer <= 0) {
                e.fireTimer = cfg.enemyFireCooldown + Random.nextInt(60)
                val dx = px - e.x; val dy = py - e.y
                val d = hypot(dx, dy).coerceAtLeast(1f)
                newBullets.add(Bullet(e.x - 20f, e.y, dx / d * cfg.eBulletSpd, dy / d * cfg.eBulletSpd, false))
            }
        }
        enemies.removeAll { it.x < -130f }

        // Update turrets
        turrets.forEach { t ->
            t.x -= cfg.bgSpeed
            val dx = px - t.x
            val dy = py - (H - GROUND)
            var da = atan2(dy, dx) - t.angle
            while (da > PI)  da -= (2 * PI).toFloat()
            while (da < -PI) da += (2 * PI).toFloat()
            t.angle += da * 0.05f
            if (--t.fireTimer <= 0) {
                t.fireTimer = cfg.turretFireCooldown + Random.nextInt(60)
                newBullets.add(Bullet(
                    t.x, H - GROUND - 12f,
                    cos(t.angle) * cfg.eBulletSpd,
                    sin(t.angle) * cfg.eBulletSpd,
                    false
                ))
            }
        }
        turrets.removeAll { it.x < -70f }
        bullets.addAll(newBullets)

        // Move bullets
        bullets.forEach { b -> b.x += b.vx; b.y += b.vy }

        // Player bullets vs enemies
        val deadBullets = mutableSetOf<Bullet>()
        val deadEnemies = mutableSetOf<Enemy>()
        for (b in bullets.filter { it.friendly }) {
            for (e in enemies) {
                if (e !in deadEnemies && dist(b.x, b.y, e.x, e.y) < 46f) {
                    deadBullets.add(b)
                    if (--e.hp <= 0) {
                        deadEnemies.add(e)
                        kills++
                        explosions.add(Explosion(e.x, e.y))
                    }
                    break
                }
            }
        }
        bullets.removeAll(deadBullets)
        enemies.removeAll(deadEnemies)

        // Enemy bullets vs player
        if (playerInv == 0) {
            val hit = bullets.filter { !it.friendly && dist(it.x, it.y, px, py) < 30f }
            if (hit.isNotEmpty()) {
                bullets.removeAll(hit.toSet())
                playerInv = 90
                explosions.add(Explosion(px, py, 6f, 180))
                if (--playerHp <= 0) {
                    explosions.add(Explosion(px, py, 14f, 255))
                    state = State.GAME_OVER
                }
            }
        }

        // Remove off-screen bullets
        bullets.removeAll { it.x > W + 60 || it.x < -60 || it.y < -60 || it.y > H + 60 }

        // Update explosions
        explosions.forEach { ex -> ex.r += 2.5f; ex.alpha = (ex.alpha - 7).coerceAtLeast(0) }
        explosions.removeAll { it.alpha == 0 }
    }

    // ─── Render ──────────────────────────────────────────────────────────
    private fun renderFrame() {
        val canvas = holder.lockCanvas() ?: return
        try { renderGame(canvas) } finally { holder.unlockCanvasAndPost(canvas) }
    }

    private fun renderGame(canvas: Canvas) {
        // Sky gradient
        paint.shader = LinearGradient(
            0f, 0f, 0f, H - GROUND,
            Color.rgb(80, 140, 210), Color.rgb(190, 225, 255),
            Shader.TileMode.CLAMP
        )
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, W, H - GROUND, paint)
        paint.shader = null

        // Clouds
        paint.color = Color.argb(210, 255, 255, 255)
        clouds.forEach { c ->
            canvas.drawCircle(c.x, c.y, c.r, paint)
            canvas.drawCircle(c.x + c.r * 0.85f, c.y + 6f, c.r * 0.7f, paint)
            canvas.drawCircle(c.x - c.r * 0.7f, c.y + 9f, c.r * 0.65f, paint)
        }

        // Ground
        paint.color = Color.rgb(65, 105, 45)
        canvas.drawRect(0f, H - GROUND, W, H, paint)
        paint.color = Color.rgb(50, 88, 30)
        canvas.drawRect(0f, H - GROUND, W, H - GROUND + 10f, paint)

        // Terrain objects
        terrain.forEach { renderTerrainObj(canvas, it) }

        // Turrets
        turrets.forEach { renderTurret(canvas, it) }

        // Enemies
        enemies.forEach { renderEnemy(canvas, it) }

        // Player bullets (yellow elongated)
        paint.color = Color.rgb(255, 240, 50)
        paint.style = Paint.Style.FILL
        bullets.filter { it.friendly }.forEach { b ->
            canvas.drawOval(b.x - 14f, b.y - 4f, b.x + 14f, b.y + 4f, paint)
        }

        // Enemy bullets (red)
        paint.color = Color.rgb(255, 70, 70)
        bullets.filter { !it.friendly }.forEach { b ->
            canvas.drawCircle(b.x, b.y, 6f, paint)
        }

        // Player
        renderPlayer(canvas)

        // Explosions
        explosions.forEach { ex ->
            paint.color = Color.argb(ex.alpha, 255, 155, 0)
            canvas.drawCircle(ex.x, ex.y, ex.r, paint)
            paint.color = Color.argb(ex.alpha, 255, 255, 80)
            canvas.drawCircle(ex.x, ex.y, ex.r * 0.5f, paint)
        }

        // HUD
        renderHUD(canvas)

        // Game Over overlay
        if (state == State.GAME_OVER) {
            paint.color = Color.argb(170, 0, 0, 0)
            canvas.drawRect(0f, 0f, W, H, paint)

            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.setShadowLayer(6f, 2f, 2f, Color.BLACK)

            paint.textSize = H * 0.1f
            canvas.drawText("GAME OVER", W / 2, H / 2 - 150f, paint)

            val seconds = frame / 60
            val timeStr = "%d:%02d".format(seconds / 60, seconds % 60)
            paint.textSize = H * 0.065f
            canvas.drawText("✈ $kills  shot down", W / 2, H / 2, paint)
            canvas.drawText("⏱ $timeStr  survived", W / 2, H / 2 + 110f, paint)

            paint.textSize = H * 0.04f
            paint.color = Color.LTGRAY
            canvas.drawText("Tap anywhere to return to menu", W / 2, H / 2 + 220f, paint)
            paint.clearShadowLayer()
        }

        // Victory overlay
        if (state == State.VICTORY) {
            paint.color = Color.argb(170, 0, 0, 0)
            canvas.drawRect(0f, 0f, W, H, paint)

            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.setShadowLayer(6f, 2f, 2f, Color.BLACK)

            paint.color = Color.rgb(255, 220, 50)
            paint.textSize = H * 0.1f
            canvas.drawText("YOU MADE IT!", W / 2, H / 2 - 150f, paint)

            val seconds = frame / 60
            val timeStr = "%d:%02d".format(seconds / 60, seconds % 60)
            paint.color = Color.WHITE
            paint.textSize = H * 0.065f
            canvas.drawText("✈ $kills  shot down", W / 2, H / 2, paint)
            canvas.drawText("⏱ $timeStr  survived", W / 2, H / 2 + 110f, paint)

            paint.textSize = H * 0.04f
            paint.color = Color.LTGRAY
            canvas.drawText("Tap anywhere to return to menu", W / 2, H / 2 + 220f, paint)
            paint.clearShadowLayer()
        }
    }

    private fun renderPlayer(canvas: Canvas) {
        // Blink when invincible
        if (playerInv > 0 && playerInv % 6 < 3) return
        val x = px; val y = py

        // Wings
        val wing = Path().apply {
            moveTo(x - 5f,  y - 12f)
            lineTo(x + 20f, y - 44f)
            lineTo(x + 38f, y - 14f)
            lineTo(x + 38f, y + 14f)
            lineTo(x + 20f, y + 44f)
            lineTo(x - 5f,  y + 12f)
            close()
        }
        paint.color = Color.rgb(50, 100, 200)
        paint.style = Paint.Style.FILL
        canvas.drawPath(wing, paint)

        // Fuselage
        paint.color = Color.rgb(30, 65, 175)
        canvas.drawRoundRect(x - 60f, y - 13f, x + 60f, y + 13f, 12f, 12f, paint)

        // Tail fin
        val tail = Path().apply {
            moveTo(x - 60f, y - 13f)
            lineTo(x - 38f, y - 40f)
            lineTo(x - 24f, y - 13f)
            close()
        }
        paint.color = Color.rgb(30, 65, 175)
        canvas.drawPath(tail, paint)

        // Cockpit
        paint.color = Color.rgb(160, 220, 255)
        canvas.drawOval(x + 6f, y - 11f, x + 52f, y + 11f, paint)

        // Engine flame
        paint.color = Color.rgb(255, 140, 20)
        canvas.drawOval(x - 72f, y - 8f, x - 57f, y + 8f, paint)
        paint.color = Color.rgb(255, 240, 80)
        canvas.drawOval(x - 76f, y - 4f, x - 65f, y + 4f, paint)
    }

    private fun renderEnemy(canvas: Canvas, e: Enemy) {
        val x = e.x; val y = e.y

        // Wings (mirrored — enemy flies left)
        val wing = Path().apply {
            moveTo(x + 5f,  y - 12f)
            lineTo(x - 20f, y - 40f)
            lineTo(x - 36f, y - 14f)
            lineTo(x - 36f, y + 14f)
            lineTo(x - 20f, y + 40f)
            lineTo(x + 5f,  y + 12f)
            close()
        }
        paint.color = if (e.heavy) Color.rgb(155, 20, 20) else Color.rgb(195, 50, 50)
        paint.style = Paint.Style.FILL
        canvas.drawPath(wing, paint)

        // Fuselage
        paint.color = if (e.heavy) Color.rgb(130, 15, 15) else Color.rgb(170, 40, 40)
        canvas.drawRoundRect(x - 58f, y - 13f, x + 58f, y + 13f, 10f, 10f, paint)

        // Cockpit
        paint.color = Color.rgb(255, 150, 150)
        canvas.drawOval(x - 50f, y - 11f, x - 10f, y + 11f, paint)

        // HP bar for heavy enemies
        if (e.heavy) {
            paint.color = Color.rgb(60, 0, 0)
            canvas.drawRect(x - 34f, y - 58f, x + 34f, y - 48f, paint)
            paint.color = Color.rgb(220, 30, 30)
            canvas.drawRect(x - 34f, y - 58f, x - 34f + 68f * e.hp / e.maxHp, y - 48f, paint)
        }
    }

    private fun renderTurret(canvas: Canvas, t: Turret) {
        val x = t.x; val groundY = H - GROUND

        // Base
        paint.color = Color.rgb(55, 55, 55)
        paint.style = Paint.Style.FILL
        canvas.drawRect(x - 24f, groundY - 22f, x + 24f, groundY, paint)

        // Dome
        paint.color = Color.rgb(75, 75, 75)
        canvas.drawCircle(x, groundY - 22f, 17f, paint)

        // Barrel
        paint.color = Color.rgb(35, 35, 35)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 8f
        canvas.drawLine(
            x, groundY - 22f,
            x + cos(t.angle) * 33f, groundY - 22f + sin(t.angle) * 33f,
            paint
        )
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
    }

    private fun renderTerrainObj(canvas: Canvas, t: TerrainObj) {
        val x = t.x
        val groundY = H - GROUND
        when (t.type) {
            0 -> { // Tree
                paint.color = Color.rgb(90, 55, 20)
                canvas.drawRect(x - 6f, groundY - 52f, x + 6f, groundY, paint)
                paint.color = Color.rgb(28, 95, 28)
                canvas.drawCircle(x, groundY - 60f, 28f, paint)
                paint.color = Color.rgb(35, 115, 35)
                canvas.drawCircle(x - 8f, groundY - 70f, 18f, paint)
            }
            1 -> { // Building
                paint.color = Color.rgb(110, 95, 85)
                canvas.drawRect(x - 24f, groundY - 75f, x + 24f, groundY, paint)
                paint.color = Color.rgb(195, 215, 250)
                for (row in 0..2) for (col in 0..1) {
                    canvas.drawRect(
                        x - 18f + col * 19f, groundY - 67f + row * 23f,
                        x - 5f  + col * 19f, groundY - 56f + row * 23f,
                        paint
                    )
                }
            }
            else -> { // Bush
                paint.color = Color.rgb(35, 100, 35)
                canvas.drawOval(x - 30f, groundY - 28f, x + 30f, groundY + 4f, paint)
                paint.color = Color.rgb(45, 120, 45)
                canvas.drawOval(x - 18f, groundY - 36f, x + 18f, groundY - 6f, paint)
            }
        }
    }

    private fun renderHUD(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.LEFT
        paint.setShadowLayer(4f, 1f, 1f, Color.BLACK)

        // Score
        paint.color = Color.WHITE
        val seconds = frame / 60
        val timeStr = "%d:%02d".format(seconds / 60, seconds % 60)
        paint.textSize = H * 0.055f
        canvas.drawText("✈ $kills", 24f, H * 0.06f, paint)
        canvas.drawText("⏱ $timeStr", 24f, H * 0.115f, paint)

        // HP bar
        val barW = 200f
        val barH = 22f
        val barX = W - barW - 50f
        val barY = 30f
        val ratio = playerHp.toFloat() / cfg.playerHp.toFloat()
        val barColor = when {
            ratio > 0.6f -> Color.rgb(60, 200, 60)
            ratio > 0.3f -> Color.rgb(230, 180, 0)
            else         -> Color.rgb(220, 40, 40)
        }
        // Background
        paint.color = Color.argb(180, 30, 30, 30)
        canvas.drawRoundRect(barX, barY, barX + barW, barY + barH, 8f, 8f, paint)
        // Filled portion
        paint.color = barColor
        canvas.drawRoundRect(barX, barY, barX + barW * ratio, barY + barH, 8f, 8f, paint)
        // Border
        paint.color = Color.argb(200, 255, 255, 255)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        canvas.drawRoundRect(barX, barY, barX + barW, barY + barH, 8f, 8f, paint)
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
        // Label
        paint.textSize = H * 0.035f
        paint.textAlign = Paint.Align.RIGHT
        paint.color = Color.WHITE
        canvas.drawText("$playerHp / ${cfg.playerHp}", barX - 10f, barY + barH - 3f, paint)

        // Progress bar (top center)
        val progW = W * 0.4f
        val progH = 16f
        val progX = (W - progW) / 2f
        val progY = 18f
        val progress = distanceTraveled / totalDistance
        paint.color = Color.argb(150, 30, 30, 30)
        canvas.drawRoundRect(progX, progY, progX + progW, progY + progH, 8f, 8f, paint)
        paint.color = Color.rgb(80, 200, 120)
        canvas.drawRoundRect(progX, progY, progX + progW * progress, progY + progH, 8f, 8f, paint)
        paint.color = Color.argb(180, 255, 255, 255)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        canvas.drawRoundRect(progX, progY, progX + progW, progY + progH, 8f, 8f, paint)
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
        // Airplane icon at the end of the bar
        paint.color = Color.WHITE
        paint.textSize = progH * 1.2f
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText("✈", progX + progW * progress - 6f, progY + progH - 1f, paint)

        // Difficulty label (bottom right)
        val labels = arrayOf("EASY", "NORMAL", "HARD", "INSANE")
        val colors = intArrayOf(
            Color.rgb(76, 175, 80),
            Color.rgb(255, 193, 7),
            Color.rgb(244, 67, 54),
            Color.rgb(186, 85, 211)
        )
        paint.color = colors[difficulty]
        paint.textSize = H * 0.038f
        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText(labels[difficulty], W - 18f, H - 18f, paint)
        paint.clearShadowLayer()
    }

    // ─── Helpers ─────────────────────────────────────────────────────────
    private fun dist(x1: Float, y1: Float, x2: Float, y2: Float) = hypot(x1 - x2, y1 - y2)

    // ─── Touch ───────────────────────────────────────────────────────────
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action and MotionEvent.ACTION_MASK) {
            MotionEvent.ACTION_DOWN -> {
                if (state == State.GAME_OVER || state == State.VICTORY) {
                    (context as? GameActivity)?.finish()
                    return true
                }
                isTouching = true
                lastTouchY = event.y
                touchDeltaY = 0f
            }
            MotionEvent.ACTION_MOVE -> {
                touchDeltaY = event.y - lastTouchY
                lastTouchY = event.y
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                isTouching = false
                touchDeltaY = 0f
            }
        }
        return true
    }

    // ─── Lifecycle ───────────────────────────────────────────────────────
    fun resume() {
        if (!isPlaying) {
            isPlaying = true
            thread = Thread(this).also { it.start() }
        }
    }

    fun pause() {
        isPlaying = false
        try { thread?.join(500) } catch (_: InterruptedException) { }
        thread = null
    }
}

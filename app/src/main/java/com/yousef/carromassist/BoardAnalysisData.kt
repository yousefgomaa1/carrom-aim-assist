package com.yousef.carromassist

import java.util.Locale

enum class DiscRole { STRIKER, COIN, UNKNOWN }

val DetectedDisc.role: DiscRole
    get() = when (color) {
        DiscColor.GREEN -> DiscRole.STRIKER
        DiscColor.RED, DiscColor.DARK, DiscColor.LIGHT -> DiscRole.COIN
        DiscColor.UNKNOWN -> DiscRole.UNKNOWN
    }

/** Converts source-image pixel coordinates into the physics engine's 0..1 board space. */
data class MappedBoardState(
    val board: Board,
    val striker: Disc?,
    val targets: List<Disc>,
    val sourceBounds: PixelBounds
)

object VisionPhysicsMapper {
    fun map(detection: BoardDetection): MappedBoardState? {
        val bounds = detection.boardBounds ?: return null
        if (bounds.width < 2 || bounds.height < 2) return null

        fun mapDisc(disc: DetectedDisc, index: Int): Disc {
            val x = ((disc.centerX - bounds.left) / (bounds.width - 1)).coerceIn(0.0, 1.0)
            val y = ((disc.centerY - bounds.top) / (bounds.height - 1)).coerceIn(0.0, 1.0)
            val radius = (disc.radius / minOf(bounds.width, bounds.height)).coerceIn(0.006, 0.08)
            return Disc(
                id = "${disc.color.name.lowercase()}-$index",
                position = Vec2(x, y),
                radius = radius,
                isStriker = disc.role == DiscRole.STRIKER
            )
        }

        val mapped = detection.discs.mapIndexed { index, disc -> mapDisc(disc, index) }
        val strikerIndex = detection.discs.indices
            .filter { detection.discs[it].role == DiscRole.STRIKER }
            .maxByOrNull { detection.discs[it].confidence }
        val striker = strikerIndex?.let { mapped[it] }
        val targets = mapped.filterIndexed { index, _ -> detection.discs[index].role == DiscRole.COIN }
        val minSide = minOf(bounds.width, bounds.height).toDouble()
        val mappedPockets = detection.pockets.map { pocket ->
            Pocket(
                pocket.id,
                Vec2(
                    ((pocket.centerX - bounds.left) / (bounds.width - 1)).coerceIn(0.0, 1.0),
                    ((pocket.centerY - bounds.top) / (bounds.height - 1)).coerceIn(0.0, 1.0)
                ),
                (pocket.radius / minSide).coerceIn(0.01, 0.10)
            )
        }
        val physicsBoard = Board(pockets = mappedPockets.ifEmpty { Board().pockets })
        return MappedBoardState(physicsBoard, striker, targets, bounds)
    }
}


/** Small first-pass advisor. Its score is heuristic until measured Yalla physics is available. */
object VisionShotAdvisor {
    fun suggest(state: MappedBoardState): ShotPlan? {
        val striker = state.striker ?: return null
        val nearestTarget = state.targets.minByOrNull { it.position.distance(striker.position) } ?: return null
        return ShotPlanner(CarromPhysics(state.board)).bestShot(
            striker = striker,
            targets = listOf(nearestTarget),
            pockets = state.board.pockets,
            speedCandidates = listOf(0.65, 0.90)
        )
    }
}

/** Stable, dependency-free JSON export for datasets and offline inspection. */
object BoardDetectionJson {
    fun encode(detection: BoardDetection, imageWidth: Int, imageHeight: Int): String {
        require(imageWidth > 0 && imageHeight > 0)
        fun number(value: Double) = String.format(Locale.US, "%.5f", value)
        fun quote(value: String) = "\"" + value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r") + "\""

        val bounds = detection.boardBounds
        val boardJson = bounds?.let {
            """{"left":${it.left},"top":${it.top},"right":${it.right},"bottom":${it.bottom},"width":${it.width},"height":${it.height}}"""
        } ?: "null"
        val pocketsJson = detection.pockets.map { pocket ->
            """{"id":${quote(pocket.id)},"centerX":${number(pocket.centerX)},"centerY":${number(pocket.centerY)},"radius":${number(pocket.radius)},"confidence":${number(pocket.confidence)},"source":${quote(pocket.source.name)}}"""
        }.joinToString(",")
        val discsJson = detection.discs.mapIndexed { index, disc ->
            val normalizedX = bounds?.let { (disc.centerX - it.left) / (it.width - 1).coerceAtLeast(1) }
            val normalizedY = bounds?.let { (disc.centerY - it.top) / (it.height - 1).coerceAtLeast(1) }
            """{"id":${quote("disc-${index + 1}")},"color":${quote(disc.color.name)},"role":${quote(disc.role.name)},"centerX":${number(disc.centerX)},"centerY":${number(disc.centerY)},"radius":${number(disc.radius)},"normalizedX":${normalizedX?.let(::number) ?: "null"},"normalizedY":${normalizedY?.let(::number) ?: "null"},"confidence":${number(disc.confidence)}}"""
        }.joinToString(",")
        return """{"schemaVersion":1,"image":{"width":$imageWidth,"height":$imageHeight},"board":$boardJson,"pockets":[$pocketsJson],"discs":[$discsJson],"message":${quote(detection.message)}}"""
    }
}

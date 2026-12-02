package id.cames.notch

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.max

/** Core Block Blast move search. Coordinates are zero-based (row, column). */
object BlockBlastSolver {
    data class Cell(val row: Int, val col: Int)
    data class Piece(val name: String, val cells: List<Cell>) {
        init { require(cells.isNotEmpty()) }
    }
    data class Placement(val pieceIndex: Int, val row: Int, val col: Int, val cells: List<Cell>)
    data class Result(
        val placements: List<Placement>,
        val linesCleared: Int,
        val board: List<List<Boolean>>,
        val complete: Boolean
    )

    private data class Node(
        val board: Array<BooleanArray>,
        val placements: List<Placement>,
        val cleared: Int,
        val progress: Int
    )

    fun solve(board: List<List<Boolean>>, pieces: List<Piece>, size: Int = 8): Result? {
        require(board.size == size && board.all { it.size == size })
        require(pieces.size in 1..3)
        var frontier = listOf(Node(Array(size) { r -> BooleanArray(size) { c -> board[r][c] } }, emptyList(), 0, 0))
        for (pieceIndex in pieces.indices) {
            val piece = pieces[pieceIndex]
            val next = ArrayList<Node>()
            for (node in frontier) {
                val seen = HashSet<String>()
                for (r in 0 until size) for (c in 0 until size) {
                    if (!fits(node.board, piece, r, c, size)) continue
                    val placed = Array(size) { node.board[it].clone() }
                    for (cell in piece.cells) placed[r + cell.row][c + cell.col] = true
                    val clearedRows = (0 until size).filter { rr -> (0 until size).all { cc -> placed[rr][cc] } }
                    val clearedCols = (0 until size).filter { cc -> (0 until size).all { rr -> placed[rr][cc] } }
                    for (rr in clearedRows) for (cc in 0 until size) placed[rr][cc] = false
                    for (cc in clearedCols) for (rr in 0 until size) placed[rr][cc] = false
                    val key = placed.joinToString("") { row -> row.joinToString("") { if (it) "1" else "0" } }
                    if (!seen.add(key)) continue
                    val move = Placement(pieceIndex, r, c, piece.cells)
                    next.add(Node(placed, node.placements + move, node.cleared + clearedRows.size + clearedCols.size, node.progress + piece.cells.size))
                }
            }
            if (next.isEmpty()) return frontier.maxWithOrNull(compareBy<Node> { it.cleared }.thenBy { it.progress })?.toResult(false)
            frontier = next
        }
        return frontier.maxWithOrNull(
            compareBy<Node> { it.cleared * 1000 + emptySpacesNearFilledLines(it.board) }
                .thenBy { -roughness(it.board) }
        )?.toResult(true)
    }

    private fun Node.toResult(done: Boolean) = Result(
        placements, cleared, board.map { row -> row.map { it } }, done
    )

    private fun fits(board: Array<BooleanArray>, p: Piece, r: Int, c: Int, n: Int): Boolean =
        p.cells.all { it.row + r in 0 until n && it.col + c in 0 until n && !board[it.row + r][it.col + c] }

    private fun emptySpacesNearFilledLines(b: Array<BooleanArray>): Int {
        var score = 0
        for (r in b.indices) {
            val filled = b[r].count { it }
            score += if (filled >= 5) filled * 2 else filled
        }
        for (c in b.indices) {
            val filled = b.count { it[c] }
            score += if (filled >= 5) filled * 2 else filled
        }
        return score
    }

    private fun roughness(b: Array<BooleanArray>): Int {
        var value = 0
        for (r in b.indices) for (c in b.indices) if (b[r][c]) {
            if (r == 0 || !b[r - 1][c]) value++
            if (c == 0 || !b[r][c - 1]) value++
        }
        return value
    }
}

/** Transparent diagonal-hatch preview. Place this view over the game board. */
class BlockBlastHatchView(context: Context) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(62, 40, 220, 255) }
    private val hatch = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 100, 235, 255)
        strokeWidth = 2.2f * resources.displayMetrics.density
        style = Paint.Style.STROKE
    }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 130, 245, 255)
        strokeWidth = 1.5f * resources.displayMetrics.density
        style = Paint.Style.STROKE
    }
    private var boardRect = RectF()
    private var boardSize = 8
    private var cellSize = 0f
    private var targets: List<BlockBlastSolver.Cell> = emptyList()

    fun showMove(boardBounds: RectF, cells: List<BlockBlastSolver.Cell>, size: Int = 8) {
        boardRect = RectF(boardBounds)
        boardSize = size.coerceAtLeast(1)
        cellSize = boardRect.width() / boardSize
        targets = cells.toList()
        invalidate()
    }

    fun clearMove() { targets = emptyList(); invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (cellSize <= 0f) return
        val save = canvas.save()
        canvas.clipRect(boardRect)
        for (cell in targets) {
            if (cell.row !in 0 until boardSize || cell.col !in 0 until boardSize) continue
            val inset = cellSize * 0.07f
            val rect = RectF(
                boardRect.left + cell.col * cellSize + inset,
                boardRect.top + cell.row * cellSize + inset,
                boardRect.left + (cell.col + 1) * cellSize - inset,
                boardRect.top + (cell.row + 1) * cellSize - inset
            )
            canvas.drawRoundRect(rect, cellSize * 0.08f, cellSize * 0.08f, fill)
            val hatchSave = canvas.save()
            val path = Path().apply { addRoundRect(rect, cellSize * 0.08f, cellSize * 0.08f, Path.Direction.CW) }
            canvas.clipPath(path)
            val spacing = max(7f * resources.displayMetrics.density, cellSize * 0.22f)
            var x = rect.left - rect.height()
            while (x < rect.right) {
                canvas.drawLine(x, rect.bottom, x + rect.height(), rect.top, hatch)
                x += spacing
            }
            canvas.restoreToCount(hatchSave)
            canvas.drawRoundRect(rect, cellSize * 0.08f, cellSize * 0.08f, border)
        }
        canvas.restoreToCount(save)
    }
}

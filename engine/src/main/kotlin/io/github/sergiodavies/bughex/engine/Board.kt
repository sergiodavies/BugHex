// Port of Mzinga (https://github.com/jonthysell/Mzinga), Copyright (c) 2015-2025 Jon Thysell,
// used under the MIT License (see LICENSE-Mzinga.md).
// Translation and changes Copyright (c) 2026 Sergio Davies, licensed under the
// GNU General Public License version 3 or later (see LICENSE and NOTICE.md).
// SPDX-License-Identifier: GPL-3.0-or-later AND MIT
//
// Faithful port of Mzinga.Core.Board: same rules, same move generation order, same Zobrist keys.
// Comments from the original are kept where they explain the logic.

package io.github.sergiodavies.bughex.engine

class InvalidMoveException(val move: Move, message: String = "You can't move that piece there.") : Exception(message)

class BoardHistoryItem(val move: Move, val moveString: String) {
    override fun toString(): String = moveString
}

class BoardHistory : Iterable<BoardHistoryItem> {
    private val items = ArrayList<BoardHistoryItem>()

    val count: Int get() = items.size

    operator fun get(index: Int): BoardHistoryItem = items[index]

    val lastMove: Move? get() = if (items.isNotEmpty()) items[items.size - 1].move else null

    internal fun add(move: Move, moveStr: String) {
        items.add(BoardHistoryItem(move, moveStr))
    }

    internal fun undoLast() {
        items.removeAt(items.size - 1)
    }

    override fun iterator(): Iterator<BoardHistoryItem> = items.iterator()
}

class Board(val gameType: GameType = GameType.Base) {

    var boardState: BoardState = BoardState.NotStarted
        private set

    val gameInProgress: Boolean get() = boardState.gameInProgress
    val gameIsOver: Boolean get() = boardState.gameIsOver

    private var _currentTurn = 0

    var currentTurn: Int
        get() = _currentTurn
        private set(value) {
            require(value >= 0) { "value" }
            val oldColor = currentColor

            _currentTurn = value

            if (oldColor != currentColor) {
                // Turn has changed
                zobristHash.toggleTurn()
            }

            resetState()
            resetCaches()
        }

    val currentPlayerTurn: Int get() = 1 + currentTurn / 2

    val currentColor: Int get() = currentTurn % PlayerColor.NumPlayerColors

    val currentTurnQueenInPlay: Boolean
        get() = pieceInPlay(if (currentColor == PlayerColor.White) PieceName.wQ else PieceName.bQ)

    val boardHistory = BoardHistory()

    private var _lastPieceMoved = PieceName.INVALID

    var lastPieceMoved: Int
        get() = _lastPieceMoved
        private set(value) {
            val old = _lastPieceMoved
            _lastPieceMoved = value
            if (old != value) {
                zobristHash.toggleLastMovedPiece(old)
                zobristHash.toggleLastMovedPiece(value)
            }
        }

    val zobristKey: Long get() = zobristHash.value

    private val piecePositions = IntArray(PieceName.NumPieceNames) { Position.NullPosition.packed }
    private val pieceGrid = ByteArray(Position.BoardSize * Position.BoardSize * Position.BoardStackSize) { PieceName.INVALID.toByte() }

    private var cachedValidPlacementsReady = false
    private val cachedValidPlacements = PositionSet(32)

    private var cachedValidMoves: MoveSet? = null

    private var cachedEnemyQueenNeighbors: PositionSet? = null

    private val partOfHive = BooleanArray(PieceName.NumPieceNames)
    private val piecesToLookAt = IntArray(PieceName.NumPieceNames)

    private val zobristHash = ZobristHash()

    fun getGameString(): String {
        val sb = StringBuilder()
        sb.append("${gameType.gameTypeString};$boardState;${PlayerColor.toString(currentColor)}[$currentPlayerTurn]")
        for (item in boardHistory) {
            sb.append(";${item.moveString}")
        }
        return sb.toString()
    }

    fun getValidMoves(): MoveSet {
        var moves = cachedValidMoves
        if (moves == null) {
            moves = MoveSet()
            cachedValidMoves = moves

            if (gameInProgress) {
                val startPiece = if (currentColor == PlayerColor.White) PieceName.wQ else PieceName.bQ
                val endPiece = if (currentColor == PlayerColor.White) PieceName.bQ else PieceName.NumPieceNames
                for (pn in startPiece until endPiece) {
                    getValidMoves(pn, moves)
                }

                if (moves.count == 0) {
                    moves.fastAdd(Move.PassMove)
                }
            }
        }
        return moves
    }

    fun play(move: Move, moveString: String = "") {
        if (move == Move.PassMove) {
            pass()
            return
        }

        if (gameIsOver) {
            throw InvalidMoveException(move, "You can't play, the game is over.")
        }

        if (!getValidMoves().contains(move)) {
            if (Enums.getColor(move.pieceName) != currentColor) {
                throw InvalidMoveException(move, "It's not that player's turn.")
            }

            if (!Enums.pieceNameIsEnabledForGameType(move.pieceName, gameType)) {
                throw InvalidMoveException(move, "That piece is not enabled in this game.")
            }

            if (move.destination == Position.NullPosition) {
                throw InvalidMoveException(move, "You can't put a piece back into your hand.")
            }

            if (currentPlayerTurn == 1 && Enums.getBugType(move.pieceName) == BugType.QueenBee) {
                throw InvalidMoveException(move, "You can't play your Queen Bee on your first turn.")
            }

            if (!currentTurnQueenInPlay) {
                if (currentPlayerTurn == 4 && Enums.getBugType(move.pieceName) != BugType.QueenBee) {
                    throw InvalidMoveException(move, "You must play your Queen Bee on or before your fourth turn.")
                } else if (pieceInPlay(move.pieceName)) {
                    throw InvalidMoveException(move, "You can't move a piece in play until you've played your Queen Bee.")
                }
            }

            if (!placingPieceInOrder(move.pieceName)) {
                throw InvalidMoveException(move, "When there are multiple pieces of the same bug type, you must play the pieces in order.")
            }

            if (hasPieceAt(move.destination)) {
                throw InvalidMoveException(move, "You can't move there because a piece already exists at that position.")
            }

            if (pieceInPlay(move.pieceName)) {
                if (!pieceIsOnTop(move.pieceName)) {
                    throw InvalidMoveException(move, "You can't move that piece because it has another piece on top of it.")
                } else if (!canMoveWithoutBreakingHive(move.pieceName)) {
                    throw InvalidMoveException(move, "You can't move that piece because it will break the hive.")
                }
            }

            throw InvalidMoveException(move)
        }

        trustedPlay(move, moveString)
    }

    fun pass() {
        if (gameIsOver) {
            throw InvalidMoveException(Move.PassMove, "You can't pass, the game is over.")
        }

        if (!getValidMoves().contains(Move.PassMove)) {
            throw InvalidMoveException(Move.PassMove, "You can't pass when you have valid moves.")
        }

        trustedPlay(Move.PassMove, Move.PassString)
    }

    fun tryPlayMove(move: Move, moveString: String = ""): Boolean {
        if (getValidMoves().contains(move)) {
            trustedPlay(move, moveString)
            return true
        }
        return false
    }

    fun tryUndoLastMove(): Boolean {
        if (boardHistory.count > 0) {
            val lastMove = boardHistory[boardHistory.count - 1]

            if (lastMove.move != Move.PassMove) {
                setPosition(lastMove.move.pieceName, lastMove.move.source, true)
            }

            boardHistory.undoLast()

            lastPieceMoved = boardHistory.lastMove?.pieceName ?: PieceName.INVALID
            currentTurn--

            return true
        }
        return false
    }

    fun getMoveString(move: Move): String {
        if (move == Move.PassMove) {
            return Move.PassString
        }

        val startPiece = PieceName.toString(move.pieceName)

        if (currentTurn == 0 && move.destination == Position.OriginPosition) {
            return startPiece
        }

        var endPiece = ""

        if (move.destination.stack > 0) {
            val pieceBelow = getPieceAt(move.destination.getBelow())
            endPiece = PieceName.toString(pieceBelow)
        } else {
            setPosition(move.pieceName, Position.NullPosition, false)
            for (dir in 0 until Direction.NumDirections) {
                val neighborPosition = move.destination.getNeighborAt(dir)
                val neighbor = getPieceOnTopAt(neighborPosition)

                if (neighbor != PieceName.INVALID) {
                    endPiece = PieceName.toString(neighbor)
                    when (dir) {
                        0 -> endPiece += "\\" // Up
                        1 -> endPiece = "/$endPiece" // UpRight
                        2 -> endPiece = "-$endPiece" // DownRight
                        3 -> endPiece = "\\" + endPiece // Down
                        4 -> endPiece += "/" // DownLeft
                        5 -> endPiece += "-" // UpLeft
                    }
                    break
                }
            }
            setPosition(move.pieceName, move.source, false)
        }

        if (endPiece != "") {
            return "$startPiece $endPiece"
        }

        throw IllegalArgumentException("move")
    }

    fun tryGetMoveString(move: Move): String? = try {
        getMoveString(move)
    } catch (e: Exception) {
        null
    }

    /** Port of TryParseMove: returns the move and its normalised MoveString, or null. */
    fun tryParseMove(moveString: String): Pair<Move, String>? {
        val p = Move.tryParseMoveString(moveString) ?: return null
        val resultString = Move.buildMoveString(p.isPass, p.startPiece, p.beforeSeparator, p.endPiece, p.afterSeparator)

        if (p.isPass) {
            return Pair(Move.PassMove, resultString)
        }

        val source = Position(piecePositions[p.startPiece])

        var destination = Position.OriginPosition

        if (p.endPiece != PieceName.INVALID) {
            val targetPosition = Position(piecePositions[p.endPiece])

            if (p.beforeSeparator != '\u0000') {
                // Moving piece on the left-hand side of the target piece
                when (p.beforeSeparator) {
                    '-' -> destination = targetPosition.getNeighborAt(Direction.UpLeft).getBottom()
                    '/' -> destination = targetPosition.getNeighborAt(Direction.DownLeft).getBottom()
                    '\\' -> destination = targetPosition.getNeighborAt(Direction.Up).getBottom()
                }
            } else if (p.afterSeparator != '\u0000') {
                // Moving piece on the right-hand side of the target piece
                when (p.afterSeparator) {
                    '-' -> destination = targetPosition.getNeighborAt(Direction.DownRight).getBottom()
                    '/' -> destination = targetPosition.getNeighborAt(Direction.UpRight).getBottom()
                    '\\' -> destination = targetPosition.getNeighborAt(Direction.Down).getBottom()
                }
            } else {
                // Moving piece on top of target piece
                destination = targetPosition.getAbove()
            }

            if (targetPosition.stack < 0) {
                // Technically putting piece back in hand, move can be parsed but will surely be invalid if played
                destination = targetPosition
            }
        }

        return Pair(Move(p.startPiece, source, destination), resultString)
    }

    fun isNoisyMove(move: Move): Boolean {
        if (move == Move.PassMove) {
            return false
        }

        var neighbors = cachedEnemyQueenNeighbors
        if (neighbors == null) {
            neighbors = PositionSet(8)
            cachedEnemyQueenNeighbors = neighbors

            val enemyQueenPosition = getPosition(if (currentColor == PlayerColor.White) PieceName.bQ else PieceName.wQ)

            if (enemyQueenPosition != Position.NullPosition) {
                // Add queen's neighboring positions
                for (dir in 0 until Direction.NumDirections) {
                    neighbors.add(enemyQueenPosition.getNeighborAt(dir))
                }
            }
        }

        return neighbors.contains(move.destination) && !neighbors.contains(getPosition(move.pieceName))
    }

    /** Perft, following https://www.chessprogramming.org/Perft. Returns null if cancelled. */
    fun calculatePerft(depth: Int, isCancelled: () -> Boolean = { false }): Long? {
        if (depth == 0) {
            return 1
        }

        val validMoves = getValidMoves()

        if (depth == 1) {
            return validMoves.count.toLong()
        }

        var nodes: Long? = null

        for (move in validMoves) {
            if (isCancelled()) {
                break
            }

            trustedPlay(move)

            val value = calculatePerft(depth - 1, isCancelled)
            tryUndoLastMove()

            if (value == null) {
                return null
            }

            nodes = (nodes ?: 0L) + value
        }

        return nodes
    }

    fun getBoardMetrics(): BoardMetrics {
        val boardMetrics = BoardMetrics()
        boardMetrics.boardState = boardState

        // Get the metrics for the current turn
        if (gameInProgress) {
            val currentValidMoves = getValidMoves()
            setCurrentPlayerMetrics(boardMetrics, currentValidMoves)

            // Save off cache objects until return
            val enemyQueenNeighbors = cachedEnemyQueenNeighbors

            // Spoof going to the next turn to get the opponent's metrics
            currentTurn++

            val nextValidMoves = getValidMoves()
            setCurrentPlayerMetrics(boardMetrics, nextValidMoves)
            currentTurn--

            // Returned, so reload saved cached objects
            cachedEnemyQueenNeighbors = enemyQueenNeighbors

            cachedValidMoves = currentValidMoves
        }

        return boardMetrics
    }

    private fun setCurrentPlayerMetrics(boardMetrics: BoardMetrics, moveSet: MoveSet) {
        val startPiece = if (currentColor == PlayerColor.White) PieceName.wQ else PieceName.bQ
        val endPiece = if (currentColor == PlayerColor.White) PieceName.bQ else PieceName.NumPieceNames
        for (pieceName in startPiece until endPiece) {
            if (Enums.pieceNameIsEnabledForGameType(pieceName, gameType)) {
                val metrics = boardMetrics[pieceName]
                val pieceInPlay = pieceInPlay(pieceName)
                if (pieceInPlay) {
                    boardMetrics.piecesInPlay++
                    metrics.inPlay = 1
                } else {
                    boardMetrics.piecesInHand++
                    metrics.inPlay = 0
                }

                // Move metrics
                var noisyCount = 0
                var quietCount = 0
                for (move in moveSet) {
                    if (move.pieceName == pieceName) {
                        if (isNoisyMove(move)) noisyCount++ else quietCount++
                    }
                }
                metrics.noisyMoveCount = noisyCount
                metrics.quietMoveCount = quietCount
                metrics.isPinned = if (noisyCount + quietCount == 0) 1 else 0
                metrics.isCovered = if (pieceInPlay && !pieceIsOnTop(pieceName)) 1 else 0

                countNeighbors(pieceName, metrics)
            }
        }
    }

    fun clone(): Board {
        val board = Board(gameType)
        for (item in boardHistory) {
            board.trustedPlay(item.move, item.moveString)
        }
        return board
    }

    private fun getValidMoves(pieceName: Int, moveSet: MoveSet) {
        if (Enums.pieceNameIsEnabledForGameType(pieceName, gameType) && placingPieceInOrder(pieceName)) {
            if (currentTurn == 0) {
                // First turn by white
                if (pieceName != PieceName.wQ) {
                    moveSet.fastAdd(Move(pieceName, Position.NullPosition, Position.OriginPosition))
                }
            } else if (currentTurn == 1) {
                // First turn by black
                if (pieceName != PieceName.bQ) {
                    for (dir in 0 until Direction.NumDirections) {
                        moveSet.fastAdd(Move(pieceName, Position.NullPosition, Position.OriginNeighbors[dir]))
                    }
                }
            } else if (pieceInHand(pieceName)) {
                // Piece is in hand
                if (currentPlayerTurn != 4 ||
                    (currentPlayerTurn == 4 &&
                        (currentTurnQueenInPlay || (!currentTurnQueenInPlay && Enums.getBugType(pieceName) == BugType.QueenBee)))
                ) {
                    calculateValidPlacements()
                    for (placement in cachedValidPlacements) {
                        moveSet.fastAdd(Move(pieceName, Position.NullPosition, placement))
                    }
                }
            } else if (pieceName != lastPieceMoved && currentTurnQueenInPlay && pieceIsOnTop(pieceName)) {
                // Piece is in play and not covered
                if (canMoveWithoutBreakingHive(pieceName)) {
                    // Look for basic valid moves of played pieces who can move
                    when (Enums.getBugType(pieceName)) {
                        BugType.QueenBee -> getValidQueenBeeMoves(pieceName, moveSet)
                        BugType.Spider -> getValidSpiderMoves(pieceName, moveSet)
                        BugType.Beetle -> getValidBeetleMoves(pieceName, moveSet)
                        BugType.Grasshopper -> getValidGrasshopperMoves(pieceName, moveSet)
                        BugType.SoldierAnt -> getValidSoldierAntMoves(pieceName, moveSet)
                        BugType.Mosquito -> getValidMosquitoMoves(pieceName, moveSet, false)
                        BugType.Ladybug -> getValidLadybugMoves(pieceName, moveSet)
                        BugType.Pillbug -> {
                            val newMoves = MoveSet()
                            getValidPillbugBasicMoves(pieceName, newMoves)
                            getValidPillbugSpecialMoves(pieceName, newMoves)
                            moveSet.add(newMoves)
                        }
                    }
                } else {
                    // Check for special ability moves
                    when (Enums.getBugType(pieceName)) {
                        BugType.Mosquito -> getValidMosquitoMoves(pieceName, moveSet, true)
                        BugType.Pillbug -> getValidPillbugSpecialMoves(pieceName, moveSet)
                    }
                }
            }
        }
    }

    private fun calculateValidPlacements() {
        if (!cachedValidPlacementsReady) {
            cachedValidPlacements.clear()

            // Loop through pieces of the same color as the current turn
            val startPiece = if (currentColor == PlayerColor.White) PieceName.wQ else PieceName.bQ
            val endPiece = if (currentColor == PlayerColor.White) PieceName.bQ else PieceName.NumPieceNames
            for (pn in startPiece until endPiece) {
                if (pieceIsOnTop(pn)) {
                    val bottomPosition = Position(piecePositions[pn]).getBottom()
                    var dir = 0
                    while (dir < Direction.NumDirections) {
                        val neighbor = bottomPosition.getNeighborAt(dir)
                        val neighborPiece = getPieceOnTopAt(neighbor)

                        if (neighborPiece != PieceName.INVALID) {
                            // Neighbor has a piece
                            if (Enums.getColor(neighborPiece) != currentColor) {
                                // Neighbor is the opposite color, skip the following direction
                                dir++
                            }
                        } else {
                            // Neighboring position is empty, verify its neighbors are empty or same color
                            val originalPieceDir = (dir + (Direction.NumDirections / 2)) % Direction.NumDirections

                            var validPlacement = true
                            for (dir2 in 0 until Direction.NumDirections) {
                                if (dir2 != originalPieceDir) {
                                    val surroundingPosition = neighbor.getNeighborAt(dir2)
                                    val surroundingPiece = getPieceOnTopAt(surroundingPosition)
                                    if (surroundingPiece != PieceName.INVALID && Enums.getColor(surroundingPiece) != currentColor) {
                                        validPlacement = false
                                        break
                                    }
                                }
                            }

                            if (validPlacement) {
                                cachedValidPlacements.add(neighbor)
                            }
                        }
                        dir++
                    }
                }
            }

            cachedValidPlacementsReady = true
        }
    }

    private fun getValidQueenBeeMoves(pieceName: Int, moveSet: MoveSet) {
        getValidSlides(pieceName, moveSet, 1)
    }

    private fun getValidSpiderMoves(pieceName: Int, moveSet: MoveSet) {
        getValidSlides(pieceName, moveSet, 3)
    }

    private fun getValidBeetleMoves(pieceName: Int, moveSet: MoveSet) {
        val piecePosition = Position(piecePositions[pieceName])

        // Look in all directions
        for (direction in 0 until Direction.NumDirections) {
            val newPosition = piecePosition.getNeighborAt(direction)

            val topNeighbor = getPieceOnTopAt(newPosition)

            // Get positions to left and right or direction we're heading
            val leftOfTarget = Direction.leftOf(direction)
            val rightOfTarget = Direction.rightOf(direction)
            val leftNeighborPosition = piecePosition.getNeighborAt(leftOfTarget)
            val rightNeighborPosition = piecePosition.getNeighborAt(rightOfTarget)

            val topLeftNeighbor = getPieceOnTopAt(leftNeighborPosition)
            val topRightNeighbor = getPieceOnTopAt(rightNeighborPosition)

            // At least one neighbor is present
            // (Mzinga uses uint here; the values are never negative after the take-off decrement
            // because the beetle is on the board, so Int behaves identically.)
            var currentHeight = piecePosition.stack + 1
            val destinationHeight = if (topNeighbor != PieceName.INVALID) Position(piecePositions[topNeighbor]).stack + 1 else 0

            val topLeftNeighborHeight = if (topLeftNeighbor != PieceName.INVALID) Position(piecePositions[topLeftNeighbor]).stack + 1 else 0
            val topRightNeighborHeight = if (topRightNeighbor != PieceName.INVALID) Position(piecePositions[topRightNeighbor]).stack + 1 else 0

            // "Take-off" beetle
            currentHeight--

            if (!(currentHeight == 0 && destinationHeight == 0 && topLeftNeighborHeight == 0 && topRightNeighborHeight == 0)) {
                // Logic from http://boardgamegeek.com/wiki/page/Hive_FAQ#toc9
                if (!(destinationHeight < topLeftNeighborHeight && destinationHeight < topRightNeighborHeight &&
                        currentHeight < topLeftNeighborHeight && currentHeight < topRightNeighborHeight)
                ) {
                    val targetMove = Move(pieceName, piecePosition, Position(newPosition.q, newPosition.r, destinationHeight))
                    moveSet.fastAdd(targetMove)
                }
            }
        }
    }

    private fun getValidGrasshopperMoves(pieceName: Int, moveSet: MoveSet) {
        val startingPosition = Position(piecePositions[pieceName])

        for (dir in 0 until Direction.NumDirections) {
            var landingPosition = startingPosition.getNeighborAt(dir)

            var distance = 0
            while (hasPieceAt(landingPosition)) {
                // Jump one more in the same direction
                landingPosition = landingPosition.getNeighborAt(dir)
                distance++
            }

            if (distance > 0) {
                // Can only move if there's at least one piece in the way
                moveSet.fastAdd(Move(pieceName, startingPosition, landingPosition))
            }
        }
    }

    private fun getValidSoldierAntMoves(pieceName: Int, moveSet: MoveSet) {
        getValidSlides(pieceName, moveSet)
    }

    private fun getValidMosquitoMoves(pieceName: Int, moveSet: MoveSet, specialAbilityOnly: Boolean) {
        val position = getPosition(pieceName)

        if (position.stack > 0 && !specialAbilityOnly) {
            // Mosquito on top acts like a beetle
            getValidBeetleMoves(pieceName, moveSet)
            return
        }

        val bugTypesEvaluated = BooleanArray(BugType.NumBugTypes)

        for (dir in 0 until Direction.NumDirections) {
            val neighborPosition = position.getNeighborAt(dir)
            val neighborPieceName = getPieceOnTopAt(neighborPosition)

            val neighborBugType = Enums.getBugType(neighborPieceName)

            if (neighborPieceName != PieceName.INVALID && !bugTypesEvaluated[neighborBugType]) {
                val newMoves = MoveSet()
                if (specialAbilityOnly) {
                    if (neighborBugType == BugType.Pillbug) {
                        getValidPillbugSpecialMoves(pieceName, newMoves)
                    }
                } else {
                    when (neighborBugType) {
                        BugType.QueenBee -> getValidQueenBeeMoves(pieceName, newMoves)
                        BugType.Spider -> getValidSpiderMoves(pieceName, newMoves)
                        BugType.Beetle -> getValidBeetleMoves(pieceName, newMoves)
                        BugType.Grasshopper -> getValidGrasshopperMoves(pieceName, newMoves)
                        BugType.SoldierAnt -> getValidSoldierAntMoves(pieceName, newMoves)
                        BugType.Ladybug -> getValidLadybugMoves(pieceName, newMoves)
                        BugType.Pillbug -> {
                            getValidPillbugBasicMoves(pieceName, newMoves)
                            getValidPillbugSpecialMoves(pieceName, newMoves)
                        }
                    }
                }

                moveSet.add(newMoves)

                bugTypesEvaluated[neighborBugType] = true
            }
        }
    }

    private fun getValidLadybugMoves(pieceName: Int, moveSet: MoveSet) {
        val startingPosition = getPosition(pieceName)

        val firstMoves = MoveSet()
        getValidBeetleMoves(pieceName, firstMoves)

        for (firstMove in firstMoves) {
            if (firstMove.destination.stack > 0) {
                setPosition(pieceName, firstMove.destination, false)

                val secondMoves = MoveSet()
                getValidBeetleMoves(pieceName, secondMoves)

                for (secondMove in secondMoves) {
                    if (secondMove.destination.stack > 0) {
                        setPosition(pieceName, secondMove.destination, false)

                        val thirdMoves = MoveSet()
                        getValidBeetleMoves(pieceName, thirdMoves)

                        for (thirdMove in thirdMoves) {
                            if (thirdMove.destination.stack == 0 && thirdMove.destination != startingPosition) {
                                moveSet.add(Move(pieceName, startingPosition, thirdMove.destination))
                            }
                        }

                        setPosition(pieceName, firstMove.destination, false)
                    }
                }

                setPosition(pieceName, startingPosition, false)
            }
        }
    }

    private fun getValidPillbugBasicMoves(pieceName: Int, moveSet: MoveSet) {
        getValidSlides(pieceName, moveSet, 1)
    }

    private fun getValidPillbugSpecialMoves(pieceName: Int, moveSet: MoveSet) {
        val position = getPosition(pieceName)
        val positionAboveTargetPiece = position.getAbove()

        for (dir in 0 until Direction.NumDirections) {
            val neighborPosition = position.getNeighborAt(dir)
            val neighborPieceName = getPieceAt(neighborPosition)

            if (neighborPieceName != PieceName.INVALID && neighborPieceName != lastPieceMoved &&
                !hasPieceAt(neighborPosition, Direction.Above) && canMoveWithoutBreakingHive(neighborPieceName)
            ) {
                // Piece can be moved
                val firstMove = Move(neighborPieceName, neighborPosition, positionAboveTargetPiece)
                val firstMoves = MoveSet()
                getValidBeetleMoves(neighborPieceName, firstMoves)
                if (firstMoves.contains(firstMove)) {
                    // Piece can be moved on top
                    setPosition(neighborPieceName, positionAboveTargetPiece, false)

                    val secondMoves = MoveSet()
                    getValidBeetleMoves(neighborPieceName, secondMoves)

                    for (secondMove in secondMoves) {
                        if (secondMove.destination.stack == 0 && secondMove.destination != neighborPosition) {
                            moveSet.add(Move(neighborPieceName, neighborPosition, secondMove.destination))
                        }
                    }

                    setPosition(neighborPieceName, neighborPosition, false)
                }
            }
        }
    }

    private fun getValidSlides(pieceName: Int, moveSet: MoveSet, fixedRange: Int = 0) {
        val startingPosition = getPosition(pieceName)
        setPosition(pieceName, Position.NullPosition, false)

        if (fixedRange > 0) {
            getValidSlides(pieceName, moveSet, startingPosition, startingPosition, startingPosition, fixedRange, fixedRange == 1)
        } else {
            getValidSlides(pieceName, moveSet, startingPosition, startingPosition, startingPosition)
        }

        setPosition(pieceName, startingPosition, false)
    }

    private fun getValidSlides(pieceName: Int, moveSet: MoveSet, startingPosition: Position, lastPosition: Position, currentPosition: Position) {
        for (slideDirection in 0 until Direction.NumDirections) {
            val slidePosition = currentPosition.getNeighborAt(slideDirection)

            if (slidePosition != lastPosition && slidePosition != startingPosition && !hasPieceAt(slidePosition)) {
                // Slide position is open
                if (hasPieceAt(currentPosition, Direction.rightOf(slideDirection)) != hasPieceAt(currentPosition, Direction.leftOf(slideDirection))) {
                    // Can slide into slide position
                    val move = Move(pieceName, startingPosition, slidePosition)
                    if (moveSet.add(move)) {
                        getValidSlides(pieceName, moveSet, startingPosition, currentPosition, slidePosition)
                    }
                }
            }
        }
    }

    private fun getValidSlides(
        pieceName: Int, moveSet: MoveSet, startingPosition: Position, lastPosition: Position, currentPosition: Position,
        remainingSlides: Int, fastAdd: Boolean,
    ) {
        if (remainingSlides == 0) {
            val move = Move(pieceName, startingPosition, currentPosition)
            if (fastAdd) {
                moveSet.fastAdd(move)
            } else {
                moveSet.add(move)
            }
        } else {
            for (slideDirection in 0 until Direction.NumDirections) {
                val slidePosition = currentPosition.getNeighborAt(slideDirection)
                if (slidePosition != lastPosition && slidePosition != startingPosition && !hasPieceAt(slidePosition)) {
                    // Slide position is open
                    if (hasPieceAt(currentPosition, Direction.rightOf(slideDirection)) != hasPieceAt(currentPosition, Direction.leftOf(slideDirection))) {
                        // Can slide into slide position
                        getValidSlides(pieceName, moveSet, startingPosition, currentPosition, slidePosition, remainingSlides - 1, fastAdd)
                    }
                }
            }
        }
    }

    fun trustedPlay(move: Move, moveStr: String = "") {
        boardHistory.add(move, moveStr)

        if (move != Move.PassMove) {
            setPosition(move.pieceName, move.destination, true)
        }

        currentTurn++
        lastPieceMoved = move.pieceName
    }

    internal fun placingPieceInOrder(pieceName: Int): Boolean {
        if (Position(piecePositions[pieceName]).stack < 0) {
            when (pieceName) {
                PieceName.wS2, PieceName.wB2, PieceName.wG2, PieceName.wG3, PieceName.wA2, PieceName.wA3,
                PieceName.bS2, PieceName.bB2, PieceName.bG2, PieceName.bG3, PieceName.bA2, PieceName.bA3,
                -> return Position(piecePositions[pieceName - 1]).stack >= 0
            }
        }
        return true
    }

    fun getPosition(pieceName: Int): Position = Position(piecePositions[pieceName])

    private fun gridIndex(q: Int, r: Int, stack: Int): Int =
        (((Position.BoardSize / 2) + q) * Position.BoardSize + ((Position.BoardSize / 2) + r)) * Position.BoardStackSize + stack

    internal fun setPosition(pieceName: Int, position: Position, updateZobrist: Boolean) {
        val oldPosition = getPosition(pieceName)

        if (oldPosition.stack >= 0) {
            if (updateZobrist) {
                zobristHash.togglePiece(pieceName, oldPosition)
            }
            pieceGrid[gridIndex(oldPosition.q, oldPosition.r, oldPosition.stack)] = PieceName.INVALID.toByte()
        }

        piecePositions[pieceName] = position.packed

        if (position.stack >= 0) {
            if (updateZobrist) {
                zobristHash.togglePiece(pieceName, position)
            }
            pieceGrid[gridIndex(position.q, position.r, position.stack)] = pieceName.toByte()
        }
    }

    private fun getPieceAt(position: Position): Int =
        pieceGrid[gridIndex(position.q, position.r, position.stack)].toInt()

    private fun getPieceAt(position: Position, direction: Int): Int =
        pieceGrid[gridIndex(
            position.q + Position.NeighborDeltas[direction * 3],
            position.r + Position.NeighborDeltas[direction * 3 + 1],
            position.stack + Position.NeighborDeltas[direction * 3 + 2],
        )].toInt()

    fun getPieceOnTopAt(position: Position): Int {
        var topPieceName = PieceName.INVALID
        val base = gridIndex(position.q, position.r, 0)
        for (stack in 0 until Position.BoardStackSize) {
            val pieceName = pieceGrid[base + stack].toInt()
            if (pieceName == PieceName.INVALID) {
                break
            }
            topPieceName = pieceName
        }
        return topPieceName
    }

    private fun hasPieceAt(position: Position): Boolean = getPieceAt(position) != PieceName.INVALID

    private fun hasPieceAt(position: Position, direction: Int): Boolean = getPieceAt(position, direction) != PieceName.INVALID

    fun pieceInHand(pieceName: Int): Boolean = Position(piecePositions[pieceName]).stack < 0

    fun pieceInPlay(pieceName: Int): Boolean = Position(piecePositions[pieceName]).stack >= 0

    private fun pieceIsOnTop(pieceName: Int): Boolean =
        pieceInPlay(pieceName) && !hasPieceAt(Position(piecePositions[pieceName]), Direction.Above)

    /** True if the piece is in play and nothing is stacked on it (for the UI). */
    fun isOnTop(pieceName: Int): Boolean = pieceIsOnTop(pieceName)

    /** All pieces stacked at (q, r), bottom first (for the UI). */
    fun getStackAt(q: Int, r: Int): IntArray {
        val result = ArrayList<Int>(2)
        val base = gridIndex(q, r, 0)
        for (stack in 0 until Position.BoardStackSize) {
            val pn = pieceGrid[base + stack].toInt()
            if (pn == PieceName.INVALID) break
            result.add(pn)
        }
        return result.toIntArray()
    }

    internal fun canMoveWithoutBreakingHive(pieceName: Int): Boolean {
        val position = Position(piecePositions[pieceName])
        if (position.stack == 0) {
            // Try gaps heuristic
            var gaps = 0
            var lastHasPiece: Boolean? = null
            for (dir in 0 until Direction.NumDirections) {
                val hasPiece = hasPieceAt(position, dir)
                if (lastHasPiece != null && lastHasPiece != hasPiece) {
                    gaps++
                    if (gaps > 2) {
                        break
                    }
                }
                lastHasPiece = hasPiece
            }

            if (gaps <= 2) {
                return true
            }

            // Temporarily remove piece from board
            setPosition(pieceName, Position.NullPosition, false)

            // Determine if the hive is broken
            val isOneHive = isOneHive()

            // Return piece to the board
            setPosition(pieceName, position, false)

            return isOneHive
        }
        return true
    }

    internal fun isOneHive(): Boolean {
        var piecesVisited = 0

        // Find a piece on the board to start checking
        var startingPiece = PieceName.INVALID
        for (pn in 0 until PieceName.NumPieceNames) {
            if (pieceInHand(pn)) {
                partOfHive[pn] = true
                piecesVisited++
            } else {
                partOfHive[pn] = false
                if (startingPiece == PieceName.INVALID && Position(piecePositions[pn]).stack == 0) {
                    // Save off a starting piece on the bottom
                    startingPiece = pn
                    partOfHive[pn] = true
                    piecesVisited++
                }
            }
        }

        // There is at least one piece on the board
        if (startingPiece != PieceName.INVALID && piecesVisited < PieceName.NumPieceNames) {
            // Breadth-first walk; a fixed array works as the queue since each piece is enqueued at most once.
            var head = 0
            var tail = 0
            piecesToLookAt[tail++] = startingPiece

            while (head < tail) {
                val currentPiece = piecesToLookAt[head++]

                val currentPosition = Position(piecePositions[currentPiece])

                // Check all pieces at this stack level
                for (dir in 0 until Direction.NumDirections) {
                    val neighborPiece = getPieceAt(currentPosition, dir)
                    if (neighborPiece != PieceName.INVALID && !partOfHive[neighborPiece]) {
                        piecesToLookAt[tail++] = neighborPiece
                        partOfHive[neighborPiece] = true
                        piecesVisited++
                    }
                }

                // Check for all pieces above this one
                var pieceAbove = getPieceAt(currentPosition, Direction.Above)
                while (PieceName.INVALID != pieceAbove) {
                    partOfHive[pieceAbove] = true
                    piecesVisited++
                    pieceAbove = getPieceAt(Position(piecePositions[pieceAbove]), Direction.Above)
                }
            }
        }

        return piecesVisited == PieceName.NumPieceNames
    }

    private fun countNeighbors(pieceName: Int): Int {
        var count = 0
        if (pieceInPlay(pieceName)) {
            val position = Position(piecePositions[pieceName])
            for (dir in 0 until Direction.NumDirections) {
                if (getPieceAt(position, dir) != PieceName.INVALID) count++
            }
        }
        return count
    }

    private fun countNeighbors(pieceName: Int, metrics: PieceMetrics) {
        var friendlyCount = 0
        var enemyCount = 0

        if (pieceInPlay(pieceName)) {
            val pieceColor = Enums.getColor(pieceName)
            val position = Position(piecePositions[pieceName])

            for (dir in 0 until Direction.NumDirections) {
                val neighbor = getPieceAt(position, dir)
                if (neighbor != PieceName.INVALID) {
                    if (pieceColor == Enums.getColor(neighbor)) {
                        friendlyCount++
                    } else {
                        enemyCount++
                    }
                }
            }
        }

        metrics.friendlyNeighborCount = friendlyCount
        metrics.enemyNeighborCount = enemyCount
    }

    private fun resetState() {
        val whiteQueenSurrounded = countNeighbors(PieceName.wQ) == 6
        val blackQueenSurrounded = countNeighbors(PieceName.bQ) == 6

        boardState = if (whiteQueenSurrounded && blackQueenSurrounded) {
            BoardState.Draw
        } else if (whiteQueenSurrounded) {
            BoardState.BlackWins
        } else if (blackQueenSurrounded) {
            BoardState.WhiteWins
        } else {
            if (currentTurn == 0) BoardState.NotStarted else BoardState.InProgress
        }
    }

    private fun resetCaches() {
        cachedValidPlacementsReady = false
        cachedValidMoves = null
        cachedEnemyQueenNeighbors = null
    }

    companion object {
        fun parseGameString(gameStr: String, trustedPlay: Boolean = false): Board {
            val split = gameStr.split(';')

            val gameType = GameType.parse(split[0])
                ?: throw IllegalArgumentException("Unable to parse '${split[0]}' in GameString.")

            val board = Board(gameType)

            for (i in 3 until split.size) {
                val parsed = board.tryParseMove(split[i])
                    ?: throw IllegalArgumentException("Unable to parse '${split[i]}' in GameString.")

                if (trustedPlay) {
                    board.trustedPlay(parsed.first, parsed.second)
                } else if (!board.tryPlayMove(parsed.first, parsed.second)) {
                    throw IllegalArgumentException("Unable to play '${split[i]}' in GameString.")
                }
            }

            return board
        }

        fun tryParseGameString(gameStr: String, trustedPlay: Boolean = false): Board? = try {
            parseGameString(gameStr, trustedPlay)
        } catch (e: Exception) {
            null
        }
    }
}

class PieceMetrics {
    var inPlay = 0
    var isPinned = 0
    var isCovered = 0
    var noisyMoveCount = 0
    var quietMoveCount = 0
    var friendlyNeighborCount = 0
    var enemyNeighborCount = 0
}

class BoardMetrics {
    var boardState: BoardState = BoardState.NotStarted
    var piecesInPlay = 0
    var piecesInHand = 0

    private val pieceMetrics = Array(PieceName.NumPieceNames) { PieceMetrics() }

    operator fun get(pieceName: Int): PieceMetrics = pieceMetrics[pieceName]
}

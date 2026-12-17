// Port of Mzinga (https://github.com/jonthysell/Mzinga), Copyright (c) 2015-2025 Jon Thysell,
// used under the MIT License (see LICENSE-Mzinga.md).
// Translation and changes Copyright (c) 2026 Sergio Davies, licensed under the
// GNU General Public License version 3 or later (see LICENSE and NOTICE.md).
// SPDX-License-Identifier: GPL-3.0-or-later AND MIT
//
// Mzinga's C# enums are represented here as Int constants: the engine indexes arrays
// with them in its hot loops, and Kotlin enum classes would add boxing and lookups.

package io.github.sergiodavies.bughex.engine

object PlayerColor {
    const val White = 0
    const val Black = 1
    const val NumPlayerColors = 2

    fun toString(value: Int): String = when (value) {
        White -> "White"
        Black -> "Black"
        else -> "NumPlayerColors"
    }
}

enum class BoardState {
    NotStarted,
    InProgress,
    Draw,
    WhiteWins,
    BlackWins;

    val gameInProgress: Boolean get() = this == NotStarted || this == InProgress
    val gameIsOver: Boolean get() = this == WhiteWins || this == BlackWins || this == Draw
}

object PieceName {
    const val INVALID = -1
    const val wQ = 0
    const val wS1 = 1
    const val wS2 = 2
    const val wB1 = 3
    const val wB2 = 4
    const val wG1 = 5
    const val wG2 = 6
    const val wG3 = 7
    const val wA1 = 8
    const val wA2 = 9
    const val wA3 = 10
    const val wM = 11
    const val wL = 12
    const val wP = 13
    const val bQ = 14
    const val bS1 = 15
    const val bS2 = 16
    const val bB1 = 17
    const val bB2 = 18
    const val bG1 = 19
    const val bG2 = 20
    const val bG3 = 21
    const val bA1 = 22
    const val bA2 = 23
    const val bA3 = 24
    const val bM = 25
    const val bL = 26
    const val bP = 27
    const val NumPieceNames = 28

    private val names = arrayOf(
        "wQ", "wS1", "wS2", "wB1", "wB2", "wG1", "wG2", "wG3", "wA1", "wA2", "wA3", "wM", "wL", "wP",
        "bQ", "bS1", "bS2", "bB1", "bB2", "bG1", "bG2", "bG3", "bA1", "bA2", "bA3", "bM", "bL", "bP",
    )

    fun toString(value: Int): String =
        if (value in 0 until NumPieceNames) names[value] else if (value == INVALID) "INVALID" else "NumPieceNames"

    /**
     * Case-insensitive parse of a piece name, like C#'s Enum.TryParse(s, true, out ...).
     * Unlike Enum.TryParse, numeric strings ("0") are not accepted: UHP never uses them.
     * Returns INVALID when the string is not a piece name.
     */
    fun parse(str: String): Int {
        for (i in names.indices) {
            if (names[i].equals(str, ignoreCase = true)) return i
        }
        return INVALID
    }
}

object Direction {
    const val Up = 0
    const val UpRight = 1
    const val DownRight = 2
    const val Down = 3
    const val DownLeft = 4
    const val UpLeft = 5
    const val NumDirections = 6
    const val Above = 6

    fun leftOf(value: Int): Int = (value + NumDirections - 1) % NumDirections
    fun rightOf(value: Int): Int = (value + 1) % NumDirections
}

object BugType {
    const val INVALID = -1
    const val QueenBee = 0
    const val Spider = 1
    const val Beetle = 2
    const val Grasshopper = 3
    const val SoldierAnt = 4
    const val Mosquito = 5
    const val Ladybug = 6
    const val Pillbug = 7
    const val NumBugTypes = 8

    val names = arrayOf("QueenBee", "Spider", "Beetle", "Grasshopper", "SoldierAnt", "Mosquito", "Ladybug", "Pillbug")

    fun parse(str: String): Int = names.indexOf(str)
}

enum class GameType(val gameTypeString: String) {
    Base("Base"),
    BaseM("Base+M"),
    BaseL("Base+L"),
    BaseP("Base+P"),
    BaseML("Base+ML"),
    BaseMP("Base+MP"),
    BaseLP("Base+LP"),
    BaseMLP("Base+MLP");

    companion object {
        fun parse(str: String): GameType? = entries.firstOrNull { it.gameTypeString == str }
    }
}

object Enums {
    private val colorByPiece = IntArray(PieceName.NumPieceNames) { if (it < PieceName.bQ) PlayerColor.White else PlayerColor.Black }

    private val bugTypeByPiece = intArrayOf(
        BugType.QueenBee, BugType.Spider, BugType.Spider, BugType.Beetle, BugType.Beetle,
        BugType.Grasshopper, BugType.Grasshopper, BugType.Grasshopper,
        BugType.SoldierAnt, BugType.SoldierAnt, BugType.SoldierAnt,
        BugType.Mosquito, BugType.Ladybug, BugType.Pillbug,
        BugType.QueenBee, BugType.Spider, BugType.Spider, BugType.Beetle, BugType.Beetle,
        BugType.Grasshopper, BugType.Grasshopper, BugType.Grasshopper,
        BugType.SoldierAnt, BugType.SoldierAnt, BugType.SoldierAnt,
        BugType.Mosquito, BugType.Ladybug, BugType.Pillbug,
    )

    private val bugNumByPiece = intArrayOf(
        0, 1, 2, 1, 2, 1, 2, 3, 1, 2, 3, 0, 0, 0,
        0, 1, 2, 1, 2, 1, 2, 3, 1, 2, 3, 0, 0, 0,
    )

    /** Returns PlayerColor.NumPlayerColors for an invalid piece, like Mzinga. */
    fun getColor(pieceName: Int): Int =
        if (pieceName in 0 until PieceName.NumPieceNames) colorByPiece[pieceName] else PlayerColor.NumPlayerColors

    fun getBugNum(pieceName: Int): Int =
        if (pieceName in 0 until PieceName.NumPieceNames) bugNumByPiece[pieceName] else 0

    fun getBugType(pieceName: Int): Int =
        if (pieceName in 0 until PieceName.NumPieceNames) bugTypeByPiece[pieceName] else BugType.INVALID

    private val pieceNameIsEnabledForGameType = intArrayOf(
        0b1111111111100011111111111000,
        0b1111111111110011111111111100,
        0b1111111111101011111111111010,
        0b1111111111100111111111111001,
        0b1111111111111011111111111110,
        0b1111111111110111111111111101,
        0b1111111111101111111111111011,
        0b1111111111111111111111111111,
    )

    fun pieceNameIsEnabledForGameType(pieceName: Int, gameType: GameType): Boolean {
        if (pieceName == PieceName.INVALID) return false
        return ((0b1000000000000000000000000000 ushr pieceName) and pieceNameIsEnabledForGameType[gameType.ordinal]) != 0
    }

    fun bugTypeIsEnabledForGameType(bugType: Int, gameType: GameType): Boolean = when (bugType) {
        BugType.INVALID -> false
        BugType.Mosquito -> gameType == GameType.BaseM || gameType == GameType.BaseML || gameType == GameType.BaseMP || gameType == GameType.BaseMLP
        BugType.Ladybug -> gameType == GameType.BaseL || gameType == GameType.BaseML || gameType == GameType.BaseLP || gameType == GameType.BaseMLP
        BugType.Pillbug -> gameType == GameType.BaseP || gameType == GameType.BaseMP || gameType == GameType.BaseLP || gameType == GameType.BaseMLP
        else -> true
    }

    fun gameTypeOf(mosquito: Boolean, ladybug: Boolean, pillbug: Boolean): GameType = when {
        mosquito && ladybug && pillbug -> GameType.BaseMLP
        ladybug && pillbug -> GameType.BaseLP
        mosquito && pillbug -> GameType.BaseMP
        mosquito && ladybug -> GameType.BaseML
        pillbug -> GameType.BaseP
        ladybug -> GameType.BaseL
        mosquito -> GameType.BaseM
        else -> GameType.Base
    }
}

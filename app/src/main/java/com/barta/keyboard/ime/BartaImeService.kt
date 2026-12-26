package com.barta.keyboard.ime

import com.cybermusa.nexboard.ime.NexBoardImeService

/**
 * The name Android knows the keyboard by. A phone keeps a keyboard enabled only while this class
 * name stays the same, so it keeps its first spelling. The keyboard itself is [NexBoardImeService].
 */
class BartaImeService : NexBoardImeService()

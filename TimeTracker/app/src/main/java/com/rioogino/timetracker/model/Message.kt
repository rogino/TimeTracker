package com.rioogino.timetracker.model

/// Says what was just changed, with ways to adjust or undo it
class Message(val text: String, val actions: List<MessageAction>)

class MessageAction(val label: String, val run: () -> Unit)

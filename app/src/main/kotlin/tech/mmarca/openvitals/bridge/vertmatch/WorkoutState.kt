package tech.mmarca.openvitals.bridge.vertmatch

/** What can be done with a workout, which decides the one action its row has. */
internal enum class WorkoutState {
    /** Its id is not one VertMatch takes. */
    CannotSend,

    /** The runner deleted it on VertMatch, which keeps it deleted. */
    DeletedThere,

    /** VertMatch holds a copy: it can be sent again or removed. */
    Sent,

    NotConnected,

    CanSend,
    ;

    companion object {
        fun of(sessionId: String, connection: VertMatchUiState): WorkoutState {
            val externalId = VertMatchConnection.externalIdFor(sessionId)
            return when {
                externalId == null -> CannotSend
                externalId in connection.known -> DeletedThere
                connection.status != VertMatchStatus.Connected -> NotConnected
                externalId in connection.sent -> Sent
                else -> CanSend
            }
        }
    }
}

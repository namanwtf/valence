package io.github.namanwtf.cosmos

/** The outcome of a [LinkClient] call: a value, or one of the expected [LinkError]s. The client does not throw for these. */
sealed interface LinkResult<out T> {
    data class Ok<out T>(val value: T) : LinkResult<T>
    data class Err(val error: LinkError) : LinkResult<Nothing>
}

/** The value, or null if this is an error. */
fun <T> LinkResult<T>.getOrNull(): T? = (this as? LinkResult.Ok)?.value

/** The error, or null if this is a value. */
fun LinkResult<*>.errorOrNull(): LinkError? = (this as? LinkResult.Err)?.error

/** Transforms the value and keeps an error as it is. */
inline fun <T, R> LinkResult<T>.map(transform: (T) -> R): LinkResult<R> = when (this) {
    is LinkResult.Ok -> LinkResult.Ok(transform(value))
    is LinkResult.Err -> this
}

internal inline fun <T, R> LinkResult<T>.andThen(next: (T) -> LinkResult<R>): LinkResult<R> = when (this) {
    is LinkResult.Ok -> next(value)
    is LinkResult.Err -> this
}

/** Why a Cosmos Link call failed. The first group are the provider's answers (spec §2, Errors); the last two are local. */
sealed interface LinkError {
    /** -32001: the provider's memory is locked; reads fail until the user unlocks it there. */
    data object Locked : LinkError

    /** -32002: this app is not allowed this data class and cannot ask for it (or the provider gave no way to approve). */
    data object NotAllowed : LinkError

    /**
     * -32003: the user can allow it by starting [approveAction] with `startActivityForResult`. [dataClass] names what is asked
     * for, e.g. `cards` or `memory.read.personal` (empty if the provider did not say).
     *
     * Build that intent with `setPackage(providerPackage)`, never as a bare action: [providerPackage] is the provider this
     * client was created for, already verified by [TrustPolicy], while a bare action could be answered by any app that
     * declares it and would then see what the user approves.
     */
    data class ApprovalRequired(val dataClass: String, val approveAction: String, val providerPackage: String) : LinkError

    /** -32004 from the provider (even one entry would exceed 256 KB), or a request this client refused to send for its size. */
    data object TooLarge : LinkError

    /** -32005: unknown id or uri. */
    data object NotFound : LinkError

    /** -32006 (Engram): this app already has a search or card list running there; try again in a moment. */
    data object Busy : LinkError

    /** -32601: the provider does not know the method (or tool). */
    data object UnknownMethod : LinkError

    /** -32602: the provider rejected the arguments. */
    data class InvalidParams(val message: String) : LinkError

    /**
     * -32603, any other error code, or a tool result with `isError: true`. [message] is the provider's text: for logs only,
     * never for the UI (it is not localised and may carry details the provider did not mean for display).
     */
    data class Internal(val message: String) : LinkError

    /**
     * The response broke the contract: unparsable, 256 KB or more, wrong id, no `"v":1`, missing fields; or the provider
     * reported that it could not parse our request (-32700, -32600).
     */
    data class Protocol(val message: String) : LinkError

    /** The [LinkTransport] threw: the provider died, the Binder failed, the call was interrupted. */
    data class Transport(val cause: Throwable) : LinkError
}

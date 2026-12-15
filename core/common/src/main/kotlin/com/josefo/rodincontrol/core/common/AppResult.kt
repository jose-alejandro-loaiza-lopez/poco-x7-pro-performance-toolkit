package com.josefo.rodincontrol.core.common

data class AppError(
    val code: ErrorCode,
    val detail: String? = null,
) {
    val message: String get() = if (detail.isNullOrBlank()) code.name else "${code.name}: $detail"
}

enum class ErrorCode {
    ROOT_UNAVAILABLE,
    ROOT_DENIED,
    SCRIPT_INSTALL_FAILED,
    DEVICE_UNSUPPORTED,
    INVALID_PROFILE,
    INVALID_GOVERNOR,
    INVALID_FREQUENCY,
    INVALID_OPP,
    COMMAND_FAILED,
    TIMEOUT,
    STORAGE_ERROR,
    UNKNOWN,
}

sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Failure(val error: AppError) : AppResult<Nothing>
}

inline fun <T, R> AppResult<T>.map(transform: (T) -> R): AppResult<R> = when (this) {
    is AppResult.Success -> AppResult.Success(transform(data))
    is AppResult.Failure -> this
}

inline fun <T> AppResult<T>.onSuccess(action: (T) -> Unit): AppResult<T> {
    if (this is AppResult.Success) action(data)
    return this
}

inline fun <T> AppResult<T>.onFailure(action: (AppError) -> Unit): AppResult<T> {
    if (this is AppResult.Failure) action(error)
    return this
}

fun <T> AppResult<T>.getOrNull(): T? = (this as? AppResult.Success)?.data

fun AppResult<Unit>.throwIfFailure() {
    if (this is AppResult.Failure) throw IllegalStateException(error.message)
}

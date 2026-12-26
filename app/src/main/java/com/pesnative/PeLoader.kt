package com.pesnative

object PeLoader {
    private external fun nativeTest(input: ByteArray): String

    fun test(input: ByteArray): String {
        val runtime = NativeRuntime.initialize()
        if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
            return runtime.message
        }
        return nativeTest(input)
    }
}

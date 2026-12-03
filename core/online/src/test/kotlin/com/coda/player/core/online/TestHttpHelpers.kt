package com.coda.player.core.online

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

internal fun fakeOkHttpClient(handler: (Request) -> Response): OkHttpClient {
    return OkHttpClient.Builder()
        .addInterceptor(
            Interceptor { chain ->
                handler(chain.request())
            },
        )
        .build()
}

internal fun textResponse(
    request: Request,
    code: Int = 200,
    body: String,
    contentType: String = "application/json",
): Response {
    return Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code in 200..299) "OK" else "Error")
        .body(body.toResponseBody(contentType.toMediaType()))
        .build()
}

internal fun bytesResponse(
    request: Request,
    code: Int = 200,
    bytes: ByteArray,
    contentType: String = "application/octet-stream",
): Response {
    return Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code in 200..299) "OK" else "Error")
        .header("Content-Length", bytes.size.toString())
        .body(bytes.toResponseBody(contentType.toMediaType()))
        .build()
}

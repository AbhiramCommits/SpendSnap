package com.spendsnap.server

import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.UserIdPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import java.security.MessageDigest

fun main() {
    val token =
        requireNotNull(System.getenv("SPENDSNAP_TOKEN")?.takeIf { it.length >= 16 }) { "Set SPENDSNAP_TOKEN to at least 16 characters" }
    val store = ExpenseStore(System.getenv("SPENDSNAP_DB") ?: "spendsnap-server.db")
    val port = System.getenv("PORT")?.toInt() ?: 8080
    embeddedServer(Netty, port = port) { api(store, token) }.start(wait = true)
}

/** One user per server: whoever has the token sees all expenses. */
fun Application.api(
    store: ExpenseStore,
    token: String,
) {
    install(ContentNegotiation) { json() }
    install(Authentication) {
        bearer {
            authenticate { given ->
                val same = MessageDigest.isEqual(given.token.toByteArray(), token.toByteArray())
                if (same) UserIdPrincipal("owner") else null
            }
        }
    }
    routing {
        get("/health") { call.respondText("ok") }
        authenticate {
            get("/expenses") { call.respond(mapOf("expenses" to store.all())) }
            put("/expenses/{id}") {
                val expense = call.receive<Expense>()
                val problem =
                    when {
                        expense.clientUuid != call.parameters["id"] -> "The id does not match the address"
                        expense.merchant.isBlank() -> "merchant is empty"
                        expense.amountCents <= 0 -> "amountCents must be positive"
                        else -> null
                    }
                if (problem != null) call.respond(HttpStatusCode.UnprocessableEntity, problem) else call.respond(store.put(expense))
            }
            delete("/expenses/{id}") {
                val version = call.request.queryParameters["updatedAt"]?.toLongOrNull()
                if (version == null) {
                    call.respond(HttpStatusCode.UnprocessableEntity, "updatedAt is missing")
                } else {
                    store.delete(requireNotNull(call.parameters["id"]), version)
                    call.respond(HttpStatusCode.NoContent)
                }
            }
        }
    }
}

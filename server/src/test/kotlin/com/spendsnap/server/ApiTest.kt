package com.spendsnap.server

import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class ApiTest {
    private val token = "a-token-for-the-tests"
    private val coffee = Expense("e1", "Cafe", 450, "USD", "category-meals", 1, "", updatedAt = 10)

    private fun withApi(block: suspend (HttpClient, ExpenseStore) -> Unit) =
        ExpenseStore(":memory:").use { store ->
            testApplication {
                application { api(store, token) }
                block(client, store)
            }
        }

    private suspend fun HttpClient.putExpense(expense: Expense) =
        put("/expenses/${expense.clientUuid}") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(Json.encodeToString(expense))
        }.status

    @Test
    fun repeatedUpload_leavesOneRow() =
        withApi { client, store ->
            repeat(3) { assertEquals(HttpStatusCode.OK, client.putExpense(coffee)) }
            assertEquals(listOf("Cafe"), store.all().map { it.merchant })
        }

    @Test
    fun theNewestVersionWins_whateverTheOrder() =
        withApi { client, store ->
            client.putExpense(coffee.copy(merchant = "New", updatedAt = 20))
            client.putExpense(coffee.copy(merchant = "Old", updatedAt = 10))
            assertEquals("New", store.all().single().merchant)
        }

    @Test
    fun aLateUpload_doesNotBringADeletedExpenseBack() =
        withApi { client, store ->
            client.putExpense(coffee)
            client.delete("/expenses/e1?updatedAt=20") { bearerAuth(token) }
            client.putExpense(coffee)
            assertEquals(emptyList<Expense>(), store.all())
        }

    @Test
    fun badRequests_areRefused() =
        withApi { client, store ->
            assertEquals(HttpStatusCode.Unauthorized, client.get("/expenses").status)
            assertEquals(HttpStatusCode.Unauthorized, client.get("/expenses") { bearerAuth("wrong") }.status)
            assertEquals(HttpStatusCode.UnprocessableEntity, client.putExpense(coffee.copy(amountCents = 0)))
            assertEquals(HttpStatusCode.UnprocessableEntity, client.delete("/expenses/e1") { bearerAuth(token) }.status)
            assertEquals("""{"expenses":[]}""", client.get("/expenses") { bearerAuth(token) }.bodyAsText())
            assertEquals(0, store.all().size)
        }
}

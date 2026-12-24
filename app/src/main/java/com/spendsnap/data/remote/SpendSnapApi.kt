package com.spendsnap.data.remote

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * The phone chooses the id, and the server keeps the version with the newest [ExpenseDto.updatedAt].
 * Both calls can therefore be repeated after a lost response, and arrive late or out of order.
 */
interface SpendSnapApi {
    @PUT("expenses/{id}")
    suspend fun putExpense(
        @Path("id") id: String,
        @Body expense: ExpenseDto,
    ): ExpenseDto

    @DELETE("expenses/{id}")
    suspend fun deleteExpense(
        @Path("id") id: String,
        @Query("updatedAt") updatedAt: Long,
    )

    @GET("expenses")
    suspend fun getExpenses(): ExpenseListResponse
}

package com.spendsnap.di

import com.spendsnap.core.receipt.MlKitReceiptReader
import com.spendsnap.core.receipt.ReceiptReader
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class ReceiptModule {
    @Binds
    abstract fun bindReceiptReader(reader: MlKitReceiptReader): ReceiptReader
}

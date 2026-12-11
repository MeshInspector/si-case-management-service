package io.smileinspector.cms.config

import io.micronaut.transaction.annotation.Transactional
import jakarta.inject.Singleton
import javax.sql.DataSource

@Singleton
open class CaseTableCleaner(private val dataSource: DataSource) {
    @Transactional
    open fun deleteAllCasesIncludingDeleted() {
        dataSource.connection.createStatement().use { it.executeUpdate("DELETE FROM cases") }
    }
}

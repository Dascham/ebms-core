/*
 * Copyright 2011 - 2026 Clockwork
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package nl.clockwork.ebms.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The unit-of-work semantics the engine relied on when it called EbMSDAO.executeTransaction: atomic
 * work, and nested work joining the running unit.
 */
class TransactionTemplateUnitOfWorkTest {
    private SingleConnectionDataSource dataSource;
    private JdbcTemplate jdbc;
    private TransactionTemplateUnitOfWork unitOfWork;

    @BeforeEach
    void setUp() {
        dataSource =
                new SingleConnectionDataSource(
                        "jdbc:h2:mem:unit-of-work;DB_CLOSE_DELAY=-1", "sa", "", true);
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("create table item (id int primary key)");
        unitOfWork =
                new TransactionTemplateUnitOfWork(
                        new TransactionTemplate(new DataSourceTransactionManager(dataSource)));
    }

    @AfterEach
    void tearDown() {
        jdbc.execute("drop table item");
        dataSource.destroy();
    }

    @Test
    void commitsWork() {
        unitOfWork.execute(() -> jdbc.update("insert into item values (1)"));
        assertThat(count()).isEqualTo(1);
    }

    @Test
    void rollsBackAllWorkWhenItFails() {
        assertThatThrownBy(() ->
                        unitOfWork.execute(() -> {
                            jdbc.update("insert into item values (1)");
                            throw new IllegalStateException("fail");
                        }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(count()).isZero();
    }

    @Test
    void nestedWorkJoinsTheRunningUnit() {
        assertThatThrownBy(() ->
                        unitOfWork.execute(() -> {
                            jdbc.update("insert into item values (1)");
                            unitOfWork.execute(() -> jdbc.update("insert into item values (2)"));
                            throw new IllegalStateException("fail");
                        }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(count()).isZero();
    }

    private int count() {
        return jdbc.queryForObject("select count(*) from item", Integer.class);
    }
}

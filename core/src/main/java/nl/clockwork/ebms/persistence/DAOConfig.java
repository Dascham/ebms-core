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

import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.val;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbc.JdbcLockProvider;

import nl.clockwork.ebms.client.delivery.handler.DeliveryTaskHandlerConfig;
import nl.clockwork.ebms.client.delivery.task.DeliveryTaskDAO;
import nl.clockwork.ebms.common.event.MessageEventDAO;
import nl.clockwork.ebms.common.transaction.UnitOfWork;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;

import javax.sql.DataSource;

@Configuration
@FieldDefaults(level = AccessLevel.PRIVATE)
public class DAOConfig {
    @Bean
    public EbMSDAOImpl ebMSDAO(DataSource dataSource) {
        val jdbcTemplate = new JdbcTemplate(Objects.requireNonNull(dataSource));
        return new EbMSDAOImpl(jdbcTemplate);
    }

    @Bean
    public UnitOfWork unitOfWork(
            @Qualifier("dataSourceTransactionManager") PlatformTransactionManager dataSourceTransactionManager) {
        return new TransactionTemplateUnitOfWork(
                new TransactionTemplate(Objects.requireNonNull(dataSourceTransactionManager)));
    }

    @Bean
    public MessageEventDAO messageEventDAO(DataSource dataSource) {
        return new MessageEventDAOImpl(new JdbcTemplate(Objects.requireNonNull(dataSource)));
    }

    @Bean
    public DeliveryTaskDAO deliveryTaskDAO(
            @org.jspecify.annotations.NonNull DataSource dataSource) {
        return new DeliveryTaskDAOImpl(new JdbcTemplate(dataSource));
    }

    @Bean
    public CPARepositoryImpl cpaRepository(DataSource dataSource) {
        val jdbcTemplate = new JdbcTemplate(Objects.requireNonNull(dataSource));
        return new CPARepositoryImpl(jdbcTemplate);
    }

    @Bean
    public URLMappingRepositoryImpl urlMappingRepository(
            @org.jspecify.annotations.NonNull DataSource dataSource) {
        val jdbcTemplate = new JdbcTemplate(dataSource);
        return new URLMappingRepositoryImpl(jdbcTemplate);
    }

    @Bean
    public CertificateMappingRepositoryImpl certificateMappingRepository(
            @org.jspecify.annotations.NonNull DataSource dataSource) {
        val jdbcTemplate = new JdbcTemplate(dataSource);
        return new CertificateMappingRepositoryImpl(jdbcTemplate);
    }

    /**
     * ShedLock's JDBC gate for the delivery-task executor (table {@code shedlock}); only when the
     * task handler runs.
     */
    @Bean
    @Conditional(DeliveryTaskHandlerConfig.TaskHandlerActive.class)
    public LockProvider lockProvider(DataSource dataSource) {
        return new JdbcLockProvider(dataSource);
    }
}

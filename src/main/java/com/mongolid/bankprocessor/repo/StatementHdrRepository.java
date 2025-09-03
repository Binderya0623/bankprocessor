package com.mongolid.bankprocessor.repo;

import com.mongolid.bankprocessor.model.StatementHdr;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface StatementHdrRepository extends JpaRepository<StatementHdr, Long> {
    Optional<StatementHdr> findByStatementIdAndSourceBank(String statementId, String sourceBank);
}
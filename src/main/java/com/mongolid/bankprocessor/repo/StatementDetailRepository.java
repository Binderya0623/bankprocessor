package com.mongolid.bankprocessor.repo;

import com.mongolid.bankprocessor.model.StatementDetail;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StatementDetailRepository extends JpaRepository<StatementDetail, Long> {
}
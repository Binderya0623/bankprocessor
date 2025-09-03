package com.mongolid.bankprocessor.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "statement_detail", indexes = {
        @Index(name = "idx_detail_statementid", columnList = "statementId")
})
public class StatementDetail {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String detailId;
    private String statementId; // original statement id for lookup
    @Column(name = "sourcebank", nullable = false)
    private String sourceBank;

    private LocalDateTime txnDate;
    private BigDecimal preBalance;
    private BigDecimal postBalance;
    private BigDecimal txnAmount;
    private String txnType;

    @Column(length = 2000)
    private String txnDesc;

    private String coAccount;
    private String useFlag;
    private String useFlagUserId;
    private LocalDateTime useFlagDate;
    private String status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "statement_ref_id")
    private StatementHdr statementRef;

    @Column(columnDefinition = "text")
    private String rawPayload;

    public StatementDetail() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getDetailId() {
        return detailId;
    }

    public void setDetailId(String detailId) {
        this.detailId = detailId;
    }

    public String getStatementId() {
        return statementId;
    }

    public void setStatementId(String statementId) {
        this.statementId = statementId;
    }

    public String getSourceBank() {
        return sourceBank;
    }

    public void setSourceBank(String sourceBank) {
        this.sourceBank = sourceBank;
    }

    public LocalDateTime getTxnDate() {
        return txnDate;
    }

    public void setTxnDate(LocalDateTime txnDate) {
        this.txnDate = txnDate;
    }

    public BigDecimal getPreBalance() {
        return preBalance;
    }

    public void setPreBalance(BigDecimal preBalance) {
        this.preBalance = preBalance;
    }

    public BigDecimal getPostBalance() {
        return postBalance;
    }

    public void setPostBalance(BigDecimal postBalance) {
        this.postBalance = postBalance;
    }

    public BigDecimal getTxnAmount() {
        return txnAmount;
    }

    public void setTxnAmount(BigDecimal txnAmount) {
        this.txnAmount = txnAmount;
    }

    public String getTxnType() {
        return txnType;
    }

    public void setTxnType(String txnType) {
        this.txnType = txnType;
    }

    public String getTxnDesc() {
        return txnDesc;
    }

    public void setTxnDesc(String txnDesc) {
        this.txnDesc = txnDesc;
    }

    public String getCoAccount() {
        return coAccount;
    }

    public void setCoAccount(String coAccount) {
        this.coAccount = coAccount;
    }

    public String getUseFlag() {
        return useFlag;
    }

    public void setUseFlag(String useFlag) {
        this.useFlag = useFlag;
    }

    public String getUseFlagUserId() {
        return useFlagUserId;
    }

    public void setUseFlagUserId(String useFlagUserId) {
        this.useFlagUserId = useFlagUserId;
    }

    public LocalDateTime getUseFlagDate() {
        return useFlagDate;
    }

    public void setUseFlagDate(LocalDateTime useFlagDate) {
        this.useFlagDate = useFlagDate;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public StatementHdr getStatementRef() {
        return statementRef;
    }

    public void setStatementRef(StatementHdr statementRef) {
        this.statementRef = statementRef;
    }

    public String getRawPayload() {
        return rawPayload;
    }

    public void setRawPayload(String rawPayload) {
        this.rawPayload = rawPayload;
    }
    // getters & setters...
}
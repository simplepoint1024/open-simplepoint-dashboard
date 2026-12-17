package org.simplepoint.plugin.invoice.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Commodity/service line item belonging to a physical invoice, carrying its own statutory tax
 * rate, input VAT deductibility default, and real-time reserved/consumed quota balances.
 */
@Entity
@Table(
    name = "simpoint_inv_invoice_lines",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_inv_line_no",
          columnNames = {"invoice_id", "line_no"})
    },
    indexes = {
      @Index(name = "idx_inv_lines_tenant_invoice", columnList = "tenant_id, invoice_id")
    })
public class InvoiceLineEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "invoice_id", length = 64, nullable = false)
  private String invoiceId;

  @Column(name = "line_no", nullable = false)
  private int lineNo;

  @Column(name = "goods_name", length = 255, nullable = false)
  private String goodsName;

  @Column(name = "specification", length = 128)
  private String specification;

  @Column(name = "unit", length = 32)
  private String unit;

  @Column(name = "quantity", precision = 18, scale = 4)
  private BigDecimal quantity;

  @Column(name = "unit_price", precision = 18, scale = 4)
  private BigDecimal unitPrice;

  @Column(name = "tax_class_code", length = 64)
  private String taxClassCode;

  @Column(name = "tax_rate", precision = 6, scale = 4, nullable = false)
  private BigDecimal taxRate = BigDecimal.ZERO.setScale(4);

  @Column(name = "deductible_default", nullable = false)
  private boolean deductibleDefault;

  @Column(name = "line_net", precision = 18, scale = 2, nullable = false)
  private BigDecimal lineNet = BigDecimal.ZERO.setScale(2);

  @Column(name = "line_tax", precision = 18, scale = 2, nullable = false)
  private BigDecimal lineTax = BigDecimal.ZERO.setScale(2);

  @Column(name = "line_gross", precision = 18, scale = 2, nullable = false)
  private BigDecimal lineGross = BigDecimal.ZERO.setScale(2);

  @Column(name = "reserved_gross", precision = 18, scale = 2, nullable = false)
  private BigDecimal reservedGross = BigDecimal.ZERO.setScale(2);

  @Column(name = "consumed_gross", precision = 18, scale = 2, nullable = false)
  private BigDecimal consumedGross = BigDecimal.ZERO.setScale(2);

  @Column(name = "reserved_net", precision = 18, scale = 2, nullable = false)
  private BigDecimal reservedNet = BigDecimal.ZERO.setScale(2);

  @Column(name = "consumed_net", precision = 18, scale = 2, nullable = false)
  private BigDecimal consumedNet = BigDecimal.ZERO.setScale(2);

  @Column(name = "reserved_tax", precision = 18, scale = 2, nullable = false)
  private BigDecimal reservedTax = BigDecimal.ZERO.setScale(2);

  @Column(name = "consumed_tax", precision = 18, scale = 2, nullable = false)
  private BigDecimal consumedTax = BigDecimal.ZERO.setScale(2);

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version
  @Column(name = "version")
  private Long version;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(final String tenantId) {
    this.tenantId = tenantId;
  }

  public String getInvoiceId() {
    return invoiceId;
  }

  public void setInvoiceId(final String invoiceId) {
    this.invoiceId = invoiceId;
  }

  public int getLineNo() {
    return lineNo;
  }

  public void setLineNo(final int lineNo) {
    this.lineNo = lineNo;
  }

  public String getGoodsName() {
    return goodsName;
  }

  public void setGoodsName(final String goodsName) {
    this.goodsName = goodsName;
  }

  public String getSpecification() {
    return specification;
  }

  public void setSpecification(final String specification) {
    this.specification = specification;
  }

  public String getUnit() {
    return unit;
  }

  public void setUnit(final String unit) {
    this.unit = unit;
  }

  public BigDecimal getQuantity() {
    return quantity;
  }

  public void setQuantity(final BigDecimal quantity) {
    this.quantity = quantity;
  }

  public BigDecimal getUnitPrice() {
    return unitPrice;
  }

  public void setUnitPrice(final BigDecimal unitPrice) {
    this.unitPrice = unitPrice;
  }

  public String getTaxClassCode() {
    return taxClassCode;
  }

  public void setTaxClassCode(final String taxClassCode) {
    this.taxClassCode = taxClassCode;
  }

  public BigDecimal getTaxRate() {
    return taxRate;
  }

  public void setTaxRate(final BigDecimal taxRate) {
    this.taxRate = taxRate;
  }

  public boolean isDeductibleDefault() {
    return deductibleDefault;
  }

  public void setDeductibleDefault(final boolean deductibleDefault) {
    this.deductibleDefault = deductibleDefault;
  }

  public BigDecimal getLineNet() {
    return lineNet;
  }

  public void setLineNet(final BigDecimal lineNet) {
    this.lineNet = lineNet;
  }

  public BigDecimal getLineTax() {
    return lineTax;
  }

  public void setLineTax(final BigDecimal lineTax) {
    this.lineTax = lineTax;
  }

  public BigDecimal getLineGross() {
    return lineGross;
  }

  public void setLineGross(final BigDecimal lineGross) {
    this.lineGross = lineGross;
  }

  public BigDecimal getReservedGross() {
    return reservedGross;
  }

  public void setReservedGross(final BigDecimal reservedGross) {
    this.reservedGross = reservedGross;
  }

  public BigDecimal getConsumedGross() {
    return consumedGross;
  }

  public void setConsumedGross(final BigDecimal consumedGross) {
    this.consumedGross = consumedGross;
  }

  public BigDecimal getReservedNet() {
    return reservedNet;
  }

  public void setReservedNet(final BigDecimal reservedNet) {
    this.reservedNet = reservedNet;
  }

  public BigDecimal getConsumedNet() {
    return consumedNet;
  }

  public void setConsumedNet(final BigDecimal consumedNet) {
    this.consumedNet = consumedNet;
  }

  public BigDecimal getReservedTax() {
    return reservedTax;
  }

  public void setReservedTax(final BigDecimal reservedTax) {
    this.reservedTax = reservedTax;
  }

  public BigDecimal getConsumedTax() {
    return consumedTax;
  }

  public void setConsumedTax(final BigDecimal consumedTax) {
    this.consumedTax = consumedTax;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(final Instant createdAt) {
    this.createdAt = createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(final Instant updatedAt) {
    this.updatedAt = updatedAt;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }
}

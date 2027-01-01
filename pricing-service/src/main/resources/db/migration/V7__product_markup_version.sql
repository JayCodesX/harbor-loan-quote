-- V7: Investor markup, versioned on the product (ADR-0058)
--
-- A markup is what an investor adds on top of its own rate sheet price for one product, in
-- points. It is a fixed rule for the product, applied the same way to every borrower.
--
-- Markup has its own version history, separate from the product's terms: a markup change does
-- not create a terms version, and a terms change does not create a markup version. The same
-- rules apply to both histories: immutable rows, effective_from and effective_to, windows that
-- never overlap, future dating allowed. A product with no markup version in effect has no
-- markup.

CREATE TABLE product_markup_version (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    product_id     BIGINT        NOT NULL,
    version_number INT           NOT NULL,
    release_label  VARCHAR(120)  NULL,
    effective_from DATETIME(6)   NOT NULL,
    effective_to   DATETIME(6)   NULL,
    markup_points  DECIMAL(7, 4) NOT NULL,
    created_at     DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_product_markup_version_number (product_id, version_number),
    UNIQUE KEY uk_product_markup_version_effective (product_id, effective_from),
    CONSTRAINT fk_product_markup_version_product
        FOREIGN KEY (product_id) REFERENCES pricing_products (id)
) ENGINE = InnoDB;

-- V6: A product is investor + program + term, and its terms are versioned (ADR-0057, ADR-0058)
--
-- pricing_products keeps identity: which investor buys which program at which term, plus the
-- fallback base rate used when that investor has no usable rate sheet.
--
-- product_terms_version holds the eligibility terms. Rows are immutable. A change is a new row
-- with its own effective_from; the previous row is closed by setting its effective_to to the
-- same instant, which is the only update a row ever receives. Windows for one product never
-- overlap, and effective_from may be in the future.
--
-- Fields get added over time. Core terms are columns. Later additions go in attributes_json,
-- and schema_version records which set of fields the row was written with. A reader gives an
-- older row the documented default for any field it predates (see TermsAttribute).

ALTER TABLE pricing_products
    ADD COLUMN investor_code VARCHAR(50) NULL,
    ADD COLUMN term_years    INT         NULL;

-- Rows from the single-program catalog. Each had one program code and an implied 30 year term.
-- The agency and government programs keep working under the investor that backs them; anything
-- else is parked under an inactive LEGACY investor for an admin to replace.
INSERT INTO investor (code, name, investor_type, active)
SELECT 'FANNIE_MAE', 'Fannie Mae', 'AGENCY', 1 FROM DUAL
WHERE EXISTS (SELECT 1 FROM pricing_products WHERE program_code = 'CONVENTIONAL')
  AND NOT EXISTS (SELECT 1 FROM investor WHERE code = 'FANNIE_MAE');

INSERT INTO investor (code, name, investor_type, active)
SELECT 'GINNIE_MAE', 'Ginnie Mae', 'GOVERNMENT', 1 FROM DUAL
WHERE EXISTS (SELECT 1 FROM pricing_products WHERE program_code IN ('FHA', 'VA'))
  AND NOT EXISTS (SELECT 1 FROM investor WHERE code = 'GINNIE_MAE');

INSERT INTO investor (code, name, investor_type, active)
SELECT 'LEGACY', 'Legacy catalog (no investor assigned)', 'UNCLASSIFIED', 0 FROM DUAL
WHERE EXISTS (SELECT 1 FROM pricing_products WHERE program_code NOT IN ('CONVENTIONAL', 'FHA', 'VA'))
  AND NOT EXISTS (SELECT 1 FROM investor WHERE code = 'LEGACY');

UPDATE pricing_products SET investor_code = 'FANNIE_MAE', term_years = 30 WHERE program_code = 'CONVENTIONAL';
UPDATE pricing_products SET investor_code = 'GINNIE_MAE', term_years = 30 WHERE program_code IN ('FHA', 'VA');
UPDATE pricing_products SET investor_code = 'LEGACY', term_years = 30, active = 0 WHERE investor_code IS NULL;

-- The old unique key allowed one product per program. Its name depends on whether Flyway or
-- Hibernate created the table, so look it up.
SET @old_key = (SELECT index_name
                FROM information_schema.statistics
                WHERE table_schema = DATABASE()
                  AND table_name = 'pricing_products'
                  AND column_name = 'program_code'
                  AND non_unique = 0
                  AND index_name <> 'PRIMARY'
                LIMIT 1);
SET @drop_old_key = IF(@old_key IS NULL,
                       'SELECT 1',
                       CONCAT('ALTER TABLE pricing_products DROP INDEX `', @old_key, '`'));
PREPARE drop_old_key FROM @drop_old_key;
EXECUTE drop_old_key;
DEALLOCATE PREPARE drop_old_key;

ALTER TABLE pricing_products
    MODIFY investor_code VARCHAR(50) NOT NULL,
    MODIFY term_years    INT         NOT NULL,
    ADD UNIQUE KEY uk_pricing_products_identity (investor_code, program_code, term_years),
    ADD CONSTRAINT fk_pricing_products_investor FOREIGN KEY (investor_code) REFERENCES investor (code);

CREATE TABLE product_terms_version (
    id               BIGINT         NOT NULL AUTO_INCREMENT,
    product_id       BIGINT         NOT NULL,
    version_number   INT            NOT NULL,
    schema_version   INT            NOT NULL,
    release_label    VARCHAR(120)   NULL,
    effective_from   DATETIME(6)    NOT NULL,
    effective_to     DATETIME(6)    NULL,
    min_credit_score INT            NULL,
    max_ltv          DECIMAL(5, 2)  NOT NULL,
    min_loan_amount  DECIMAL(19, 2) NOT NULL,
    max_loan_amount  DECIMAL(19, 2) NOT NULL,
    occupancies      VARCHAR(120)   NOT NULL,
    attributes_json  TEXT           NULL,
    created_at       DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_product_terms_version_number (product_id, version_number),
    UNIQUE KEY uk_product_terms_version_effective (product_id, effective_from),
    CONSTRAINT fk_product_terms_version_product
        FOREIGN KEY (product_id) REFERENCES pricing_products (id)
) ENGINE = InnoDB;

-- The term is now part of the product: a 15 year product has its own rate sheet rows and its
-- own base rate. The flat TERM rate adjustment would count the term twice, so it is retired.
UPDATE pricing_adjustment_rules SET active = 0 WHERE rule_type = 'TERM';

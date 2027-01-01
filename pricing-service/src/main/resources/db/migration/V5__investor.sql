-- V5: Investor becomes its own record (ADR-0057)
--
-- Until now investor_id on rate_sheet, llpa_adjustment and rate_change_audit was free text.
-- This migration creates the investor table, tidies the existing values, and makes rate sheets
-- and loan-level price adjustments reference an investor by its code.
--
-- No example investors are inserted here. The example catalog (names, products, rates) is
-- seed data and lives in PricingDataSeeder, where it can be switched off. The only rows this
-- migration inserts are placeholders for codes that existing rows already use, so the foreign
-- keys can be added without losing history.

CREATE TABLE investor (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    code          VARCHAR(50)  NOT NULL,
    name          VARCHAR(120) NOT NULL,
    investor_type VARCHAR(30)  NOT NULL,
    active        BIT(1)       NOT NULL DEFAULT 1,
    created_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_investor_code (code)
) ENGINE = InnoDB;

-- One spelling per investor. Earlier data could carry either style.
UPDATE rate_sheet        SET investor_id = UPPER(TRIM(investor_id));
UPDATE llpa_adjustment   SET investor_id = UPPER(TRIM(investor_id));
UPDATE rate_change_audit SET investor_id = UPPER(TRIM(investor_id));

UPDATE rate_sheet        SET investor_id = 'FANNIE_MAE'  WHERE investor_id IN ('FNMA', 'FANNIE', 'FANNIEMAE');
UPDATE rate_sheet        SET investor_id = 'FREDDIE_MAC' WHERE investor_id IN ('FHLMC', 'FREDDIE', 'FREDDIEMAC');
UPDATE rate_sheet        SET investor_id = 'GINNIE_MAE'  WHERE investor_id IN ('GNMA', 'GINNIE', 'GINNIEMAE');
UPDATE llpa_adjustment   SET investor_id = 'FANNIE_MAE'  WHERE investor_id IN ('FNMA', 'FANNIE', 'FANNIEMAE');
UPDATE llpa_adjustment   SET investor_id = 'FREDDIE_MAC' WHERE investor_id IN ('FHLMC', 'FREDDIE', 'FREDDIEMAC');
UPDATE llpa_adjustment   SET investor_id = 'GINNIE_MAE'  WHERE investor_id IN ('GNMA', 'GINNIE', 'GINNIEMAE');
UPDATE rate_change_audit SET investor_id = 'FANNIE_MAE'  WHERE investor_id IN ('FNMA', 'FANNIE', 'FANNIEMAE');
UPDATE rate_change_audit SET investor_id = 'FREDDIE_MAC' WHERE investor_id IN ('FHLMC', 'FREDDIE', 'FREDDIEMAC');
UPDATE rate_change_audit SET investor_id = 'GINNIE_MAE'  WHERE investor_id IN ('GNMA', 'GINNIE', 'GINNIEMAE');

-- Placeholder investor for every code already in use. The seeder fills in the name and type
-- for the codes it knows; an admin can do the same for any other.
INSERT INTO investor (code, name, investor_type, active)
SELECT used.investor_id, used.investor_id, 'UNCLASSIFIED', 1
FROM (SELECT investor_id FROM rate_sheet
      UNION
      SELECT investor_id FROM llpa_adjustment) used;

ALTER TABLE rate_sheet
    ADD CONSTRAINT fk_rate_sheet_investor FOREIGN KEY (investor_id) REFERENCES investor (code);

ALTER TABLE llpa_adjustment
    ADD CONSTRAINT fk_llpa_adjustment_investor FOREIGN KEY (investor_id) REFERENCES investor (code);

-- Rate sheet rates are percents (6.5000), the same unit as a product's base rate. Earlier
-- sample sheets were published as fractions (0.0650); bring those rows onto the same unit.
UPDATE rate_sheet_entry SET rate = rate * 100 WHERE rate < 1;

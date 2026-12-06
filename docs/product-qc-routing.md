# Product / Material QC masters — Taxonomy Rev.10

Implements the master-data design from `NUTALIG_Taxonomy_Rev10_Employee_User_Manual_Rev00.docx`
(MAN-MGMT-001 Rev.00, effective 06/10/2026). Existing product family, subtype and
material codes remain unchanged. No Sales Material master is introduced.

## Schema and migration

`db/changelog/20261011-001-add-product-qc-masters.yaml` is included at the end of
the existing Liquibase master changelog. It creates:

| Table | Purpose |
| --- | --- |
| `qc_route` | Nine material routes, `SPECIAL-F13`, and `QC-HOLD` |
| `qc_document` | Controlled document number and current revision pointer |
| `qc_document_revision` | Separate file metadata for each revision |
| `product_material_qc_rule` | Family/material default or subtype-specific routing |
| `product_family_qc_policy` | Additional Special Inspection Plan requirement |

Material foreign keys use `(product_material_code, product_family_code)` to match
the existing composite primary key. Subtype foreign keys also include Family;
the migration adds `uk_product_subtype1_code_family` to the existing subtype table.
MySQL columns use the existing `VARCHAR(50)` and `utf8mb4_0900_ai_ci` collation.

The stored generated `subtype1_scope_code` represents a NULL subtype as an empty
scope. A unique key on revision/family/material/scope prevents duplicate defaults
as well as duplicate specific rules. Empty subtype codes are rejected.

`qc_document.current_revision_id` is constrained together with its document ID
and the constant `current_revision_status = RELEASED`. It cannot point at another
document's revision or at a draft/retired revision. Change the current pointer
before retiring the previously selected revision. `QC-HOLD` cannot have a document.
When managing documents, create a new revision/file rather than overwrite an old
revision, release it, and update the current pointer in a transaction. Released
current revisions become readable only on or after their effective date. Retired
revisions remain stored for future historical-document references.

Existing `FileStorageService.uploadFile` stores new files with generated UUIDs;
store its returned file name plus original name, size, MIME type and SHA-256 in
the revision row. Do not persist file contents or an environment-specific public
URL in these masters. There are deliberately no fabricated QC document numbers
or file records in the seed.

## Seed and source limitations

The seed was matched to the product-master snapshot from 11/10/2026. Technical
materials are expanded from the manual's explicitly listed Technical Material
examples and Sales Material labels, within the matching Family and Subtype 1.
At migration time each specific seed checks the existing family/material/subtype
codes and names before activating a rule; changed identities are not guessed.

On that snapshot the seed produces:

- 11 QC routes.
- 595 ACTIVE subtype-specific rules, covering 139 distinct family/material pairs.
- Three ACTIVE defaults: PE bottles, Hydrogel masks, and Hydrocolloid masks.
- 165 DRAFT defaults that cannot participate in runtime routing. Many of these
  materials already have ACTIVE specific rules; their general defaults remain
  unconfirmed to avoid applying a format-specific QC to a new subtype.
- One family policy for Mask / Pad / Patch, whose actual existing code is `PF012`.
  The manual's ordinal Family 13 must not be interpreted as database code `PF013`.

`product-qc-seed-unmatched.csv` lists 32 source rows without a direct usable
family/subtype/material match. It is a source-row report, not a count of missing
technical materials. Legacy labels, unsupported technical-material examples and
the absent Printed Paper family require review; this migration does not rename
or reparent the existing product taxonomy. Family 13's source tables are empty:
only its explicit Hydrogel/Hydrocolloid exceptions and Special Plan policy are
seeded, and its other materials remain unconfirmed.

`product_qc_seed.sql` is executed once by Liquibase. Do not manually rerun it;
subsequent master changes need a new migration or a reviewed administration flow.

## Reading routing data

`ProductQcService.resolve(familyCode, materialCode, subtype1Code)` validates the
existing Family/Material/Subtype relationship and selects:

1. An ACTIVE rule for the exact Family + Material + Subtype 1.
2. Otherwise an ACTIVE Family + Material default with NULL Subtype 1.
3. Otherwise `QC-HOLD`, with `NO_MAPPING` or `MATERIAL_NOT_SELECTED`.

An explicit HOLD or inactive route on the winning specific rule does not fall
through to a default. The Family's additional Special Plan requirement is
returned even while the material route is on HOLD. Required route codes are
deduplicated. Only active documents with a RELEASED, effective current revision
belonging to that document are returned; missing files are exposed separately in
`missingDocumentRouteCodes`. A Special Plan template does not constitute a
confirmed inspection plan for an individual RFQ.

Revision selection can be configured with:

```yaml
app:
  product-taxonomy:
    active-revision: REV10
```

`REV10` is also the default in `AppProperties`, so existing configuration files
continue to work. Read-only view `v_product_material_qc_rule` exposes current
product names, `qc_material_group` and `qc_attachment_code` for ACTIVE rules and
active families/routes. Consumers must filter `taxonomy_revision` and apply the
same specific-before-default selection; the view itself lists both scopes.

Existing product APIs and RFQ/Supplier material fields retain their current
meaning. This work does not add HTTP endpoints, frontend screens, RFQ confirmation
records, quotation snapshots, or a Final Quotation gate. Those can consume the
new routing service without changing existing material keys.

## Validation

The focused tests cover migration reruns, guarded seeding, cross-family foreign
keys, duplicate specific/default scopes, document/revision ownership, revision
retention, generated MySQL SQL, real JPA repository queries, routing precedence,
explicit HOLD, inactive routes, configurable revisions and effective released files.

```sh
mvn -Djava.awt.headless=true \
  -Dtest=ProductQcMigrationTest,ProductQcServiceTest,ProductQcRepositoryIntegrationTest,ProductQcMysqlSqlTest test
```

The migration is also checked on an isolated MySQL 8 container. No migration is
run against the live database during development.

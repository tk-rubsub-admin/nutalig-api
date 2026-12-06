# Shipping containers

A `shipping_container` is one container journey. Its job number is generated from the database ID; physical container numbers may be reused after receipt or cancellation. `active_container_no` reserves the normalized physical number while LOADING, SEALED or IN_TRANSIT.

`shipping_container_load` allocates either a normal `purchase_order_delivery_detail` or an entire `purchase_order_delivery_scrap_box`. Each row snapshots contents, quantities, weights, dimensions and CBM. Cancelled loads remain for audit with `active=false`; received loads remain allocated permanently. A mixed box has a unique active reservation and cannot be split into individual components.

Normal sources may be divided only if per-carton quantity agrees with the source total, all measurements are complete, and the operator confirms uniform packaging. Totals are prorated; the final allocation takes the remaining source weights and CBM to avoid rounding drift.

## State changes

`DRAFT -> LOADING -> SEALED -> IN_TRANSIT -> RECEIVED`

- Metadata and allocations can be changed in DRAFT/LOADING.
- SEAL requires physical number, seal, carrier, destination, planned dates, positive capacity/maximum cargo weight, contents and complete cargo measurements within capacity.
- SEALED can be reopened to LOADING with a reason.
- DRAFT/LOADING/SEALED can be cancelled with a reason, releasing allocations.
- Cancel/reopen and all changes write SHIPPING_CONTAINER activity history.
- A delivery becomes IN_TRANSIT only when all normal and mixed boxes are fully allocated and all corresponding containers have departed. It becomes RECEIVED_AT_WAREHOUSE only after all corresponding containers are received. The old manual transit API rejects deliveries with active container allocations.

## Concurrency

All mutations lock the container and verify the client's version. Allocation/cancellation also lock source delivery rows in ID order. Mutation transactions use READ_COMMITTED so allocation queries after waiting for a source lock see the latest committed ledger. Database unique constraints protect active mixed-box and physical-container reservations.

## API

Base: `/v1/shipping-containers`

- `GET /?keyword=&status=&containerSize=&page=1&size=10`
- `POST /` create draft; `GET /{id}`; `PUT /{id}` update metadata
- `GET /{id}/sources?deliveryId=...` available source boxes
- `POST /{id}/loads`: version, deliveryId, either deliveryDetailId or scrapBoxId, cartonCount, confirmUniformPackaging
- `DELETE /{id}/loads/{loadId}?version=...`
- `POST /{id}/actions/{action}`: version and optional reason; actions START_LOADING, SEAL, DEPART, RECEIVE, REOPEN, CANCEL

View/create/edit/cancel use PERM_CONTAINER_VIEW/CREATE/EDIT/DELETE respectively. The migration seeds these permissions from the equivalent existing role permissions; users must refresh their authenticated permissions after deployment. Apply `20261024-002-add-shipping-containers.yaml` after the delivery and scrap-box migrations.

## Delivery allocation status

`purchase_order_delivery.container_status` is `NOT_ASSIGNED`, `PARTIALLY_ASSIGNED`, or `ASSIGNED` for SEA_FCL_20GP/SEA_FCL_40HQ; it is NULL for other shipping methods (including LAND/SEA). It describes allocation completeness, independently of delivery transport status. New FCL deliveries start NOT_ASSIGNED; add/remove/cancel recompute it while holding the delivery lock. Received containers keep their allocation.

`purchase_order_delivery_container` links each delivery to all of its active allocated containers with foreign keys to both tables and a composite primary key. A single `container_id` on a delivery would lose information when cartons are split across containers. Cancel/remove clears links when their last active allocation disappears; the original load ledger retains cancellation history. Delivery detail and search responses expose `containerStatus` and `containers: [{id,containerJobNo,containerNo}]`. The UI displays the status and links to `/container-management?containerId=...`.

Apply `20261024-004-add-delivery-container-assignment.yaml` to backfill existing allocation statuses and links from active loads.

The PO delivery search endpoint `POST /v1/purchase-orders/deliveries/search` accepts `containerStatus` (`NOT_ASSIGNED`, `PARTIALLY_ASSIGNED`, `ASSIGNED`). Omit it or send null for all deliveries, including those without a container status. The PO delivery tab uses this filter; the existing `status` delivery transport filter remains available for allocation source selection and other API callers.

## Create with pending allocations

The create page now keeps metadata and selected loads in React state. “บันทึกข้อมูลตู้” prepares the local form; choosing/removing boxes does not write to the server. “ยืนยันสร้างตู้” sends one POST `/v1/shipping-containers` with metadata and `loads: [{deliveryId,deliveryDetailId|scrapBoxId,cartonCount,confirmUniformPackaging}]`. The result remains DRAFT. On success, the page navigates to the saved ID; on conflict, metadata and pending loads remain for correction. Refreshing or leaving before confirmation discards local selections.

GET `/v1/shipping-containers/sources?containerSize=20GP&supplierShippingId=...&destinationId=...&deliveryId=...` previews compatible available boxes without creating/reserving anything. Both the server's current allocations and the current page's pending choices reduce displayed availability. Final create locks all selected deliveries in sorted ID order, rechecks routes and availability, builds load snapshots from authoritative sources, and creates the header, loads, delivery links/statuses and history in one transaction. A conflicting line rolls back the whole request. Duplicate lines within one request also share the allocation ledger.

Existing saved containers continue using versioned update/load/action endpoints. POST without loads remains supported for existing API clients; the new create page requires at least one selected load to confirm.

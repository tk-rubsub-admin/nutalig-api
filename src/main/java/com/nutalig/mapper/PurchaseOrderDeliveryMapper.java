package com.nutalig.mapper;

import com.nutalig.dto.*;
import com.nutalig.entity.PurchaseOrderDeliveryEntity;
import com.nutalig.entity.UserEntity;
import com.nutalig.repository.UserRepository;
import com.nutalig.utils.EmployeeDisplayNameUtil;
import org.apache.commons.lang3.StringUtils;
import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;

public final class PurchaseOrderDeliveryMapper {
    private PurchaseOrderDeliveryMapper() {}

    public static PurchaseOrderDeliveryDto toDto(PurchaseOrderDeliveryEntity delivery) {
        return toDto(delivery, null);
    }

    public static PurchaseOrderDeliveryDto toDto(PurchaseOrderDeliveryEntity delivery, UserRepository userRepository) {
        return populate(new PurchaseOrderDeliveryDto(), delivery, userRepository);
    }

    private static <T extends PurchaseOrderDeliveryDto> T populate(T deliveryDto, PurchaseOrderDeliveryEntity delivery,
                                                                    UserRepository userRepository) {
        deliveryDto.setId(delivery.getId());
        deliveryDto.setDeliveryNo(delivery.getDeliveryNo());
        deliveryDto.setPurchaseOrderNo(delivery.getPurchaseOrder().getPurchaseOrderNo());
        deliveryDto.setShippedAt(delivery.getShippedAt());
        deliveryDto.setExpectedWarehouseDate(delivery.getExpectedWarehouseDate());
        deliveryDto.setReceivedAt(delivery.getReceivedAt());
        deliveryDto.setShippingMethod(delivery.getShippingMethod());
        deliveryDto.setTrackingNumber(delivery.getTrackingNumber());
        deliveryDto.setInTransitDate(delivery.getInTransitDate());
        deliveryDto.setShippingLocationId(delivery.getShippingLocation() == null
                ? null : delivery.getShippingLocation().getId());
        deliveryDto.setShippingLocationName(delivery.getShippingLocationNameSnapshot());
        deliveryDto.setSupplierShippingId(delivery.getSupplierShipping() == null ? null
                : delivery.getSupplierShipping().getId());
        deliveryDto.setSupplierShippingName(delivery.getSupplierShipping() == null ? null
                : delivery.getSupplierShipping().getShippingName());
        deliveryDto.setSupplierShippingRouteId(delivery.getSupplierShippingRoute() == null ? null
                : delivery.getSupplierShippingRoute().getId());
        if (delivery.getSupplierShippingRoute() != null
                && delivery.getSupplierShippingRoute().getShippingRoute() != null) {
            var route = delivery.getSupplierShippingRoute().getShippingRoute();
            deliveryDto.setShippingRouteCode(route.getRouteCode());
            deliveryDto.setOriginLocationName(route.getOriginLocation() == null ? null
                    : route.getOriginLocation().getName());
            deliveryDto.setDestinationLocationName(route.getDestinationLocation() == null ? null
                    : route.getDestinationLocation().getName());
        }
        deliveryDto.setStatus(delivery.getStatus());
        deliveryDto.setContainerStatus(delivery.getContainerStatus());
        deliveryDto.setContainers(delivery.getContainers().stream()
                .sorted(java.util.Comparator.comparing(com.nutalig.entity.ShippingContainerEntity::getId))
                .map(container -> {
                    var ref = new PurchaseOrderDeliveryDto.ContainerReference();
                    ref.setId(container.getId());
                    ref.setContainerJobNo(container.getContainerJobNo());
                    ref.setContainerNo(container.getContainerNo());
                    return ref;
                }).toList());
        deliveryDto.setAttachments(delivery.getAttachments().stream()
                .filter(attachment -> Boolean.TRUE.equals(attachment.getActive()))
                .map(attachment -> {
                    PurchaseOrderDeliveryAttachmentDto attachmentDto = new PurchaseOrderDeliveryAttachmentDto();
                    attachmentDto.setId(attachment.getId());
                    attachmentDto.setDeliveryId(delivery.getId());
                    attachmentDto.setFileName(attachment.getFileName());
                    attachmentDto.setFileUrl(attachment.getFileUrl());
                    attachmentDto.setDeliverySection(attachment.getDeliverySection());
                    attachmentDto.setUploadedBy(attachment.getUploadedBy() == null
                            ? null : attachment.getUploadedBy().getId());
                    attachmentDto.setUploadedAt(attachment.getUploadedAt());
                    return attachmentDto;
                }).toList());
        deliveryDto.setReceipts(delivery.getReceipts().stream()
                .map(receipt -> {
                    GoodReceiptDto receiptDto = new GoodReceiptDto();
                    receiptDto.setReceiptNo(receipt.getReceiptNo());
                    receiptDto.setPurchaseOrderNo(delivery.getPurchaseOrder().getPurchaseOrderNo());
                    receiptDto.setDeliveryId(delivery.getId());
                    receiptDto.setDeliveryNo(delivery.getDeliveryNo());
                    receiptDto.setWarehouseId(receipt.getWarehouseId());
                    receiptDto.setReceivedDate(receipt.getReceivedDate());
                    receiptDto.setScheduledQcDate(receipt.getScheduledQcDate());
                    receiptDto.setReceivedBy(toUserDto(receipt.getReceivedBy()));
                    receiptDto.setStatus(receipt.getStatus());
                    receiptDto.setRemark(receipt.getRemark());
                    receiptDto.setCreatedDate(receipt.getCreatedDate());
                    return receiptDto;
                }).toList());
        deliveryDto.setRemark(delivery.getRemark());
        deliveryDto.setCreatedBy(delivery.getCreatedBy());
        deliveryDto.setUpdatedBy(delivery.getUpdatedBy());
        deliveryDto.setCreatedDate(delivery.getCreatedDate());
        deliveryDto.setUpdatedDate(delivery.getUpdatedDate());
        deliveryDto.setScrapBoxes(delivery.getScrapBoxes().stream().map(box -> {
            PurchaseOrderDeliveryScrapBoxDto boxDto = new PurchaseOrderDeliveryScrapBoxDto();
            boxDto.setId(box.getId());
            boxDto.setSortOrder(box.getSortOrder());
            boxDto.setNetWeightKg(box.getNetWeightKg());
            boxDto.setGrossWeightKg(box.getGrossWeightKg());
            boxDto.setLengthCm(box.getLengthCm());
            boxDto.setWidthCm(box.getWidthCm());
            boxDto.setHeightCm(box.getHeightCm());
            boxDto.setCbmM3(box.getCbmM3());
            return boxDto;
        }).toList());
        deliveryDto.setDetails(delivery.getDetails().stream().map(detail -> {
            PurchaseOrderDeliveryDetailDto detailDto = new PurchaseOrderDeliveryDetailDto();
            detailDto.setId(detail.getId());
            detailDto.setScrapBoxId(detail.getScrapBox() == null ? null : detail.getScrapBox().getId());
            detailDto.setPurchaseOrderDetailId(detail.getPurchaseOrderDetail().getId());
            detailDto.setPurchaseOrderDetailComponentId(detail.getPurchaseOrderDetailComponent() == null
                    ? null : detail.getPurchaseOrderDetailComponent().getId());
            detailDto.setProductName(detail.getProductNameSnapshot());
            detailDto.setComponentName(detail.getComponentNameSnapshot());
            detailDto.setQuantity(detail.getQuantity());
            detailDto.setCartonCount(detail.getCartonCount());
            detailDto.setPiecesPerCarton(detail.getPiecesPerCarton());
            detailDto.setReceivedCartonCount(detail.getReceivedCartonCount());
            detailDto.setReceivedPiecesPerCarton(detail.getReceivedPiecesPerCarton());
            detailDto.setReceivedQuantity(detail.getReceivedQuantity());
            detailDto.setReceiveStatus(detail.getReceiveStatus());
            detailDto.setWarehouseReceivedAt(detail.getWarehouseReceivedAt());
            detailDto.setWarehouseReceivedBy(detail.getWarehouseReceivedBy());
            detailDto.setWarehouseReceivedByName(resolveUserName(detail.getWarehouseReceivedBy(), userRepository));
            detailDto.setNetWeightKg(detail.getNetWeightKg());
            detailDto.setGrossWeightKg(detail.getGrossWeightKg());
            detailDto.setLengthCm(detail.getLengthCm());
            detailDto.setWidthCm(detail.getWidthCm());
            detailDto.setHeightCm(detail.getHeightCm());
            detailDto.setCbmM3(detail.getCbmM3());
            detailDto.setSortOrder(detail.getSortOrder());
            return detailDto;
        }).toList());
        return deliveryDto;
    }

    private static UserDto toUserDto(UserEntity user) {
        if (user == null) return null;
        UserDto dto = new UserDto();
        dto.setId(user.getId());
        dto.setUsername(user.getUsername());
        dto.setDisplayName(EmployeeDisplayNameUtil.format(user.getEmployeeEntity()));
        if (StringUtils.isBlank(dto.getDisplayName())) dto.setDisplayName(user.getDisplayName());
        dto.setStatus(user.getStatus() == null ? null : user.getStatus().name());
        dto.setCreatedDate(user.getCreatedDate());
        dto.setLineUserId(user.getLineUserId());
        dto.setPictureUrl(user.getPictureUrl());
        dto.setEmployeeId(user.getEmployeeEntity() == null ? null : user.getEmployeeEntity().getEmployeeId());
        if (user.getUserRoleEntity() != null) {
            UserRoleDto role = new UserRoleDto();
            role.setRoleCode(user.getUserRoleEntity().getRoleCode());
            role.setRoleNameTh(user.getUserRoleEntity().getRoleNameTh());
            role.setRoleNameEn(user.getUserRoleEntity().getRoleNameEn());
            dto.setRole(role);
        }
        return dto;
    }

    public static PurchaseOrderDeliverySearchDto toSearchDto(PurchaseOrderDeliveryEntity delivery) {
        return toSearchDto(delivery, null);
    }

    public static PurchaseOrderDeliverySearchDto toSearchDto(PurchaseOrderDeliveryEntity delivery, UserRepository userRepository) {
        PurchaseOrderDeliverySearchDto dto = populate(new PurchaseOrderDeliverySearchDto(), delivery, userRepository);
        var po = delivery.getPurchaseOrder();
        dto.setSalesOrderNo(po.getSalesOrder() == null ? null : po.getSalesOrder().getSalesOrderNo());
        dto.setSupplierId(po.getSupplier() == null ? null : po.getSupplier().getId());
        dto.setSupplierName(StringUtils.defaultIfBlank(po.getSupplierNameSnapshot(),
                po.getSupplier() == null ? null : po.getSupplier().getSupplierName()));
        dto.setTotalQuantity(dto.getDetails().stream().map(PurchaseOrderDeliveryDetailDto::getQuantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        dto.setTotalCartons(sumIfComplete(Stream.concat(
                dto.getDetails().stream().filter(item -> item.getScrapBoxId() == null)
                        .map(PurchaseOrderDeliveryDetailDto::getCartonCount),
                dto.getScrapBoxes().stream().map(box -> BigDecimal.ONE)).toList()));
        dto.setTotalCbm(sumIfComplete(Stream.concat(
                dto.getDetails().stream().filter(item -> item.getScrapBoxId() == null)
                        .map(PurchaseOrderDeliveryDetailDto::getCbmM3),
                dto.getScrapBoxes().stream().map(PurchaseOrderDeliveryScrapBoxDto::getCbmM3)).toList()));
        return dto;
    }

    private static String resolveUserName(String userId, UserRepository userRepository) {
        if (StringUtils.isBlank(userId) || userRepository == null) return userId;
        UserEntity user = userRepository.findById(userId).orElse(null);
        if (user == null) return userId;
        String employeeName = EmployeeDisplayNameUtil.format(user.getEmployeeEntity());
        return StringUtils.defaultIfBlank(employeeName,
                StringUtils.defaultIfBlank(user.getDisplayName(),
                        StringUtils.defaultIfBlank(user.getUsername(), userId)));
    }

    private static BigDecimal sumIfComplete(List<BigDecimal> values) {
        return values.stream().anyMatch(value -> value == null) ? null
                : values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}

export type DeliveryStatus =
  | 'CREATED'
  | 'AVAILABLE'
  | 'PENDING'
  | 'ASSIGNED'
  | 'ACCEPTED'
  | 'PICKED_UP'
  | 'OUT_FOR_DELIVERY'
  | 'DELIVERED'
  | 'RETURN_REQUESTED'
  | 'RETURN_ACCEPTED'
  | 'RETURN_IN_TRANSIT'
  | 'RETURNED_TO_MERCHANT'
  | 'RETURN_REJECTED'
  | 'RETURNED'
  | 'FAILED'
  | 'CANCELLED';

export interface DeliveryDto {
  id: number;
  orderId: number;
  customerId?: number;
  merchantId?: number;
  merchantName?: string;
  merchantAddress?: string;
  merchantPhone?: string;
  merchantReceivedBy?: string;
  merchantHandoverNotes?: string;
  merchantHandoverAt?: string;
  trackingNumber: string;
  deliveryAgentId?: number;
  deliveryAgentName?: string;
  deliveryAgentUsername?: string;
  status: DeliveryStatus;
  shippingAddressSnapshot?: string;
  pickupAddressSnapshot?: string;
  customerNotes?: string;
  recipientName?: string;
  recipientPhone?: string;
  deliveryAddress?: string;
  notes?: string;
  isReturn?: boolean;
  returnReason?: string;
  returnRemarks?: string;
  inspectionPassed?: boolean;
  inspectionNotes?: string;
  refundAmount?: number;
  adminFee?: number;
  grossAmount?: number;
  paymentMethod?: 'WALLET' | 'CASH_ON_DELIVERY' | 'COD' | 'UPI' | 'GPAY' | 'PHONEPE' | 'PAYTM' | 'ONLINE' | 'CARD' | string;
  assignedAt?: string;
  pickedUpAt?: string;
  deliveredAt?: string;
  actualDeliveryTime?: string;
  estimatedDeliveryTime?: string;
  createdAt: string;
  updatedAt: string;
}

export interface PublicDeliveryTrackingDto {
  trackingNumber: string;
  status: DeliveryStatus;
  estimatedDeliveryTime?: string;
  pickedUpAt?: string;
  deliveredAt?: string;
}

export interface DeliveryCreateRequest {
  orderId: number;
  customerId?: number;
  merchantId?: number;
  shippingAddressSnapshot?: string;
  pickupAddressSnapshot?: string;
  customerNotes?: string;
  deliveryAddress?: string;
  recipientName?: string;
  recipientPhone?: string;
}

export interface DeliveryAssignmentRequest {
  deliveryAgentId: number;
  deliveryAgentName?: string;
  notes?: string;
}

export interface DeliveryStatusUpdateRequest {
  status: DeliveryStatus;
  remarks?: string;
  notes?: string;
}

export type ReturnPickupStatus = 'AVAILABLE' | 'ASSIGNED' | 'PICKED_UP' | 'IN_TRANSIT' | 'RETURNED_TO_MERCHANT';

export interface ReturnPickupDto {
  id: number;
  orderId: number;
  returnRequestId: number;
  customerId: number;
  merchantId: number;
  deliveryAgentId?: number;
  deliveryAgentName?: string;
  status: ReturnPickupStatus;
  reason: string;
  customerAddress: string;
  merchantAddress: string;
  recipientName?: string;
  recipientPhone?: string;
  remarks?: string;
  receivedBy?: string;
  requestedAt: string;
  assignedAt?: string;
  pickedUpAt?: string;
  returnedAt?: string;
}

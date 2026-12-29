export type OrderStatus =
  | 'CREATED'
  | 'PENDING_PAYMENT'
  | 'PENDING'
  | 'CONFIRMED'
  | 'PROCESSING'
  | 'READY_FOR_PICKUP'
  | 'PICKED_UP'
  | 'SHIPPED'
  | 'OUT_FOR_DELIVERY'
  | 'DELIVERED'
  | 'RETURN_REQUESTED'
  | 'RETURN_ACCEPTED'
  | 'RETURN_IN_TRANSIT'
  | 'RETURNED_TO_MERCHANT'
  | 'RETURN_REJECTED'
  | 'RETURNED'
  | 'CANCELLED'
  | 'FAILED'
  | 'REFUNDED';

export type PaymentMethod = 'WALLET' | 'COD' | 'CASH_ON_DELIVERY' | 'UPI' | 'GPAY' | 'PHONEPE' | 'PAYTM';

export type OrderReturnStatus = 'REQUESTED' | 'APPROVED' | 'REJECTED' | 'PICKED_UP' | 'IN_TRANSIT' | 'RETURNED_TO_MERCHANT' | 'COMPLETED';

export interface OrderReturnDto {
  id: number;
  status: OrderReturnStatus;
  reason: string;
  customerRemarks?: string;
  remarks?: string;
  requestedAt: string;
  reviewedAt?: string;
  pickedUpAt?: string;
  returnedAt?: string;
  completedAt?: string;
  refundId?: number;
  refundAmount?: number;
  refundStatus?: string;
  restockedAt?: string;
}

export interface OrderItemDto {
  id?: number;
  productId: number;
  productName: string;
  productImageUrl?: string;
  merchantId: number;
  unitPrice: number;
  quantity: number;
  totalPrice: number;
}

export interface OrderDto {
  id: number;
  orderNumber: string;
  customerId: number;
  customerUsername: string;
  customerEmail: string;
  status: OrderStatus;
  deliveredAt?: string;
  returnEligible?: boolean;
  returnWindowEndsAt?: string;
  returnRequest?: OrderReturnDto;
  paymentMethod: PaymentMethod;
  totalAmount: number;
  shippingAddressId: number;
  shippingAddressSnapshot: string;
  cancellationReason?: string;
  returnReason?: string;
  returnRemarks?: string;
  returnRequestedAt?: string;
  returnProcessedAt?: string;
  refundAmount?: number;
  adminFee?: number;
  items: OrderItemDto[];
  version?: number;
  createdAt: string;
  updatedAt: string;
}

export interface OrderItemRequest {
  productId: number;
  quantity: number;
}

export interface OrderCreateRequest {
  shippingAddressId: number;
  shippingAddressSnapshot?: string;
  paymentMethod: PaymentMethod;
  items: OrderItemRequest[];
}

export interface OrderCancelRequest {
  reason?: string;
}

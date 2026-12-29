export interface ReviewDto {
  id: number;
  productId: number;
  customerId: number;
  customerUsername: string;
  isVerifiedPurchase?: boolean;
  rating: number;
  title: string;
  comment: string;
  imageUrl?: string;
  createdAt: string;
  updatedAt?: string;
}

export interface ProductReviewSummaryDto {
  productId: number;
  averageRating: number;
  totalReviews: number;
  recentReviews?: ReviewDto[];
}

export interface ReviewCreateRequest {
  productId: number;
  rating: number;
  title: string;
  comment: string;
  imageUrl?: string;
}

export interface ReviewUpdateRequest {
  rating: number;
  title: string;
  comment: string;
  imageUrl?: string;
}

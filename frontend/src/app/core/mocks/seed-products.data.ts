import { ProductDto, CategoryDto } from '../models/product.models';

export const SEED_CATEGORIES: CategoryDto[] = [
  { id: 1, name: 'Electronics', description: 'Smartphones, laptops, smart home devices, earbuds, and cutting-edge tech.' },
  { id: 2, name: 'Home & Living', description: 'Furniture, decor, bedding, lighting, and modern home essentials.' },
  { id: 3, name: 'Fashion', description: 'Trendy clothing, apparel, watches, designer footwear, and accessories.' },
  { id: 4, name: 'Beauty & Personal Care', description: 'Skincare serums, cosmetics, salon hair styling, and personal wellness.' },
  { id: 5, name: 'Kitchen & Dining', description: 'Cookware, dinnerware, small appliances, and kitchen essentials.' },
  { id: 6, name: 'Books & Stationary', description: 'Fiction, academic textbooks, notebooks, art supplies, and office stationery.' },
  { id: 7, name: 'Sports & Fitness', description: 'Fitness gear, gym equipment, yoga mats, sports wear, and outdoor essentials.' },
  { id: 8, name: 'Toys & Games', description: 'Board games, puzzles, action figures, RC toys, and gaming sets.' },
  { id: 9, name: 'Grocery', description: 'Fresh organic produce, staples, dairy, snacks, and daily groceries.' }
];

/**
 * Seed Products Array.
 * Set to empty so that ONLY products explicitly added by the merchant appear in the store.
 */
export const SEED_PRODUCTS: ProductDto[] = [];

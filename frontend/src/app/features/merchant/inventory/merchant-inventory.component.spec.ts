import { of, Subject, throwError } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { InventoryDto } from '../../../core/models/inventory.models';
import { ProductService } from '../../../core/services/product.service';
import { InventoryService } from '../../../core/services/inventory.service';
import { ToastService } from '../../../core/services/toast.service';
import { MerchantInventoryComponent } from './merchant-inventory.component';

const product = { id: 3, merchantId: 22, name: 'Garden lamp', description: 'Lamp', price: 25, categoryId: 7, active: true };
const inventory: InventoryDto = { productId: 3, availableStock: 8, reservedStock: 2, soldStock: 9 };

describe('Merchant inventory', () => {
  let products: jasmine.SpyObj<ProductService>;
  let stock: jasmine.SpyObj<InventoryService>;
  let toast: jasmine.SpyObj<ToastService>;
  let component: MerchantInventoryComponent;
  beforeEach(() => {
    products = jasmine.createSpyObj('ProductService', ['getMerchantProducts']);
    products.getMerchantProducts.and.returnValue(of({ content: [product], number: 0, totalPages: 2 } as any));
    stock = jasmine.createSpyObj('InventoryService', ['getInventory', 'updateStock']); stock.getInventory.and.returnValue(of(inventory));
    stock.updateStock.and.returnValue(of(inventory)); toast = jasmine.createSpyObj('ToastService', ['success', 'error']);
    component = new MerchantInventoryComponent(products, stock, {} as AuthService, toast);
  });
  afterEach(() => component.ngOnDestroy());
  it('shows a stock failure separately from zero and retries a failed row', () => {
    stock.getInventory.and.returnValue(throwError(() => new Error('Unavailable'))); component.ngOnInit();
    expect(component.items()[0].error).toBeTruthy(); component.openUpdateStockModal(component.items()[0]); expect(component.selectedItem).toBeNull();
    stock.getInventory.and.returnValue(of(inventory)); component.loadItem(component.items()[0]);
    expect(component.items()[0].error).toBe(''); expect(component.items()[0].availableQuantity).toBe(8);
  });
  it('rejects invalid quantities and preserves reserved/sold counts when saving zero available units', () => {
    component.ngOnInit(); component.openUpdateStockModal(component.items()[0]);
    component.newStockQuantity = -1; component.saveStock(); component.newStockQuantity = 1.5; component.saveStock();
    component.newStockQuantity = null; component.saveStock(); expect(stock.updateStock).not.toHaveBeenCalled();
    stock.updateStock.and.returnValue(of({ ...inventory, availableStock: 0 })); component.newStockQuantity = 0; component.saveStock();
    expect(stock.updateStock).toHaveBeenCalledOnceWith(3, 0);
    expect(component.items()[0].reservedQuantity).toBe(2); expect(component.items()[0].soldQuantity).toBe(9);
  });
  it('blocks duplicate saves and modal close while pending, and retains values on failure', () => {
    component.ngOnInit(); component.openUpdateStockModal(component.items()[0]);
    const pending = new Subject<InventoryDto>(); stock.updateStock.and.returnValue(pending);
    component.newStockQuantity = 12; component.saveStock(); component.saveStock(); component.closeModal();
    expect(stock.updateStock).toHaveBeenCalledTimes(1); expect(component.selectedItem).not.toBeNull();
    pending.error({ error: { message: 'Rejected stock change' } });
    expect(component.isSaving).toBeFalse(); expect(component.items()[0].availableQuantity).toBe(8);
    expect(component.selectedItem).not.toBeNull(); expect(toast.error).toHaveBeenCalledWith('Rejected stock change');
  });
  it('handles empty results, server failures, and search pagination', () => {
    products.getMerchantProducts.and.returnValue(of({ content: [], number: 1, totalPages: 2 } as any)); component.query = 'lamp'; component.loadInventory(1);
    expect(component.loading()).toBeFalse(); expect(component.items()).toEqual([]);
    expect(products.getMerchantProducts).toHaveBeenCalledWith(1, 15, undefined, undefined, undefined, 'lamp');
    products.getMerchantProducts.and.returnValue(throwError(() => new Error('Offline'))); component.loadInventory();
    expect(component.loading()).toBeFalse(); expect(component.error()).toBeTruthy();
  });

  it('returns to the last remaining page when listings shrink while paging inventory', () => {
    products.getMerchantProducts.and.callFake(page => of({ content: page === 0 ? [product] : [], number: page, totalPages: 1 } as any));
    component.loadInventory(2);
    expect(component.currentPage()).toBe(0);
    expect(component.items()[0].product.id).toBe(3);
  });

  it('stops handling pending stock saves after leaving the inventory page', () => {
    component.ngOnInit(); component.openUpdateStockModal(component.items()[0]);
    const pending = new Subject<InventoryDto>(); stock.updateStock.and.returnValue(pending);
    component.saveStock(); component.ngOnDestroy();
    pending.next(inventory); pending.complete();
    expect(toast.success).not.toHaveBeenCalled();
  });
});

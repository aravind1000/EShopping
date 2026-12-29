import { Component, Input, Output, EventEmitter } from '@angular/core';
import { CommonModule } from '@angular/common';
import { OrderDto } from '../../../core/models/order.models';
import { ToastService } from '../../../core/services/toast.service';

@Component({
  selector: 'app-invoice-modal', standalone: true, imports: [CommonModule],
  template: `
    <div class="invoice-backdrop" *ngIf="order" (click)="onBackdropClick($event)">
      <section class="invoice-dialog" role="dialog" aria-modal="true" aria-label="Order receipt" (click)="$event.stopPropagation()">
        <header class="toolbar"><strong>Order receipt</strong><div><button class="btn btn-primary btn-sm" (click)="printInvoice()">Print / Save PDF</button><button class="btn btn-secondary btn-sm" aria-label="Close receipt" (click)="close()">Close</button></div></header>
        <div class="invoice-sheet" id="printable-invoice">
          <h1>EShopping Zone</h1><h2>Order receipt #{{ order.orderNumber }}</h2>
          <p>Placed: {{ order.createdAt | date:'medium' }}</p><p>Status: {{ order.status }}</p><p>Payment method: {{ order.paymentMethod }}</p>
          <p *ngIf="order.customerUsername">Customer: {{ order.customerUsername }}</p><p *ngIf="order.customerEmail">Email: {{ order.customerEmail }}</p>
          <p>Delivery address: {{ order.shippingAddressSnapshot || 'Address unavailable' }}</p>
          <table><thead><tr><th>Product</th><th>Quantity</th><th>Unit price</th><th>Total</th></tr></thead>
            <tbody><tr *ngFor="let item of order.items"><td>{{ item.productName }}</td><td>{{ item.quantity }}</td><td>INR {{ item.unitPrice | number:'1.2-2' }}</td><td>INR {{ item.totalPrice | number:'1.2-2' }}</td></tr></tbody>
          </table>
          <div class="totals"><p>Items subtotal: <strong>INR {{ getItemsSubtotal(order) | number:'1.2-2' }}</strong></p><p>Delivery: <strong>INR {{ getDeliveryFee(order) | number:'1.2-2' }}</strong></p><p>Total: <strong>INR {{ order.totalAmount | number:'1.2-2' }}</strong></p></div>
          <p class="note">This receipt records the order details. Contact the seller for a tax invoice if required.</p>
        </div>
      </section>
    </div>
  `,
  styles: [`.invoice-backdrop{position:fixed;inset:0;background:#0f172abf;z-index:9999;display:flex;align-items:center;justify-content:center;padding:1rem}.invoice-dialog{background:white;border-radius:12px;width:min(860px,100%);max-height:92vh;overflow:auto}.toolbar{padding:1rem;display:flex;justify-content:space-between;align-items:center;gap:1rem;border-bottom:1px solid #ddd}.toolbar div{display:flex;gap:.5rem}.invoice-sheet{padding:2rem}table{width:100%;border-collapse:collapse;margin:1rem 0}th,td{text-align:left;padding:.75rem .25rem;border-bottom:1px solid #ddd}.totals{text-align:right}.note{color:#64748b;font-size:.85rem;margin-top:1.5rem}@media(max-width:600px){.invoice-sheet{padding:1rem}th,td{font-size:.8rem}.toolbar{flex-wrap:wrap}}`]
})
export class InvoiceModalComponent {
  @Input() order: OrderDto | null = null;
  @Output() closeEvent = new EventEmitter<void>();
  constructor(private toast: ToastService) {}
  close(): void { this.closeEvent.emit(); }
  onBackdropClick(event: MouseEvent): void { if ((event.target as HTMLElement).classList.contains('invoice-backdrop')) this.close(); }
  getItemsSubtotal(order: OrderDto | null): number {
    return Number((order?.items || []).reduce((sum, item) => sum + Number(item.totalPrice ?? item.quantity * item.unitPrice), 0).toFixed(2));
  }
  getDeliveryFee(order: OrderDto | null): number { return order ? Math.max(0, Number((order.totalAmount - this.getItemsSubtotal(order)).toFixed(2))) : 0; }
  printInvoice(): void {
    const printable = document.getElementById('printable-invoice');
    if (!printable) return;
    document.getElementById('invoice-print-iframe')?.remove();
    const frame = document.createElement('iframe'); frame.id = 'invoice-print-iframe'; frame.title = 'Printable order receipt';
    frame.style.cssText = 'position:fixed;width:0;height:0;border:0;visibility:hidden';
    document.body.appendChild(frame);
    const doc = frame.contentDocument;
    if (!doc) { frame.remove(); this.toast.error('Unable to prepare the receipt for printing.'); return; }
    frame.onload = () => { frame.contentWindow?.focus(); frame.contentWindow?.print(); };
    if (frame.contentWindow) frame.contentWindow.onafterprint = () => frame.remove();
    doc.open(); doc.write('<!doctype html><html><head><title>Order receipt</title><style>body{font:14px Arial;padding:24px;color:#1e293b}table{width:100%;border-collapse:collapse}th,td{text-align:left;padding:10px;border-bottom:1px solid #ddd}.totals{text-align:right}.note{font-size:12px;color:#555}</style></head><body>' + printable.innerHTML + '</body></html>'); doc.close();
  }
}

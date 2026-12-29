ALTER TABLE orders ADD COLUMN delivered_at TIMESTAMP(6) NULL;

CREATE TABLE order_returns (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    customer_remarks VARCHAR(1000),
    remarks VARCHAR(1000),
    requested_at TIMESTAMP(6) NOT NULL,
    reviewed_at TIMESTAMP(6) NULL,
    reviewed_by BIGINT,
    picked_up_at TIMESTAMP(6) NULL,
    returned_at TIMESTAMP(6) NULL,
    completed_at TIMESTAMP(6) NULL,
    refund_id BIGINT,
    refund_amount DECIMAL(19,2),
    refund_status VARCHAR(30),
    restocked_at TIMESTAMP(6) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uk_return_order UNIQUE (order_id),
    CONSTRAINT fk_return_order FOREIGN KEY (order_id) REFERENCES orders(id)
);

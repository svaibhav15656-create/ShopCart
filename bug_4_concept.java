public class bug_4_concept {
    
}
# Bug 4 - Removed Cart Item Comes Back

## Symptom
A shopper adds a Mouse to their cart, then removes it. The API returns 200 and the response
shows an empty cart. But when the cart is viewed again, the Mouse is back, and the row is
still in the `cart_items` table.

## How to reproduce
Restart the app (the data resets), then:

    '{"productId":2,"quantity":1}' | Set-Content -Encoding ascii mouse.json
    curl.exe -i -X POST http://localhost:8080/api/carts/1/items -H "X-User-Id: 1" -H "Content-Type: application/json" -d "@mouse.json"
    curl.exe -i -X DELETE http://localhost:8080/api/carts/1/items/1 -H "X-User-Id: 1"
    curl.exe -i http://localhost:8080/api/carts/1 -H "X-User-Id: 1"

Then in the H2 console (http://localhost:8080/h2-console, JDBC URL `jdbc:h2:mem:shopcart`,
user `sa`, empty password):

    select * from cart_items;

| Step | Before the fix | After the fix |
|------|----------------|---------------|
| DELETE response | 200, `"items":[]` | 200, `"items":[]` |
| GET cart afterwards | Mouse is back | empty cart |
| `select * from cart_items;` | 1 row | (no rows) |
| SQL log during DELETE | no delete statement | `delete from cart_items where id=?` |

## Why the response was misleading
The DELETE response is built from the Java list in memory. That list had the item removed,
so the response looked right. The database was never changed. The next request loaded the
cart from the database, and the item was still there.

## Root cause
File: `Cart.java`, the `items` field.

    @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL)
    private List<CartItem> items = new ArrayList<>();

`removeItem` calls `cart.getItems().removeIf(...)`, which only takes the item out of the
in-memory list. For Hibernate, an item removed from its parent's list is an "orphan", and
orphans are only deleted if the mapping says so. This mapping has `cascade = ALL` but no
`orphanRemoval`, so Hibernate never issues a DELETE for the row.

`cascade` passes actions on the cart (save, delete) down to its items. `orphanRemoval`
decides what happens to an item that is taken out of the list. They are separate settings.

## Fix
One attribute in `Cart.java`:

    @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<CartItem> items = new ArrayList<>();

`removeItem` needs no change. It was already removing the item from the list correctly.

## Why `@Transactional` does not fix this
`removeItem` is already `@Transactional`. A transaction only commits the changes Hibernate
decides to make. Here Hibernate decided to make no delete, so there was nothing to commit.

## Alternative fix
Delete the item explicitly through `CartItemRepository` in `removeItem`. Orphan removal fits
the existing code better, because `removeItem` already works by removing from the list.

## Side effect to know about
Checkout empties the cart with `cart.getItems().clear()`. With orphan removal, that now
deletes the rows too, which is the behaviour the README expects ("the cart is emptied").

## Concepts
- Entity state vs. database state: changing a Java object does not change the database
  unless Hibernate is told that the change should be written.
- Orphan: a child entity that was removed from its parent's collection.
- `cascade` (parent actions passed to children) is not the same as `orphanRemoval`
  (what happens to a removed child).
- A 200 response proves nothing about the database. Check the SQL log and the table.

## How to verify
1. Restart the app, add the Mouse, DELETE it.
2. The console shows `Hibernate: delete from cart_items where id=?`.
3. `select * from cart_items;` returns no rows.
4. `GET /api/carts/1` returns an empty cart.

## Interview answer in one line
"Removing an item from the list only changed memory, because the mapping had cascade but no
orphanRemoval, so Hibernate never deleted the row. I added `orphanRemoval = true`."
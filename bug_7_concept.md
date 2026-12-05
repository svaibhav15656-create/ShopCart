BUG 7: ANY USER CAN CHECK OUT SOMEONE ELSE'S CART
=================================================

SYMPTOM
-------
Alice (user 1) owns cart 1. Bob (user 2) owns cart 2.
Bob sends POST /api/carts/1/checkout with header X-User-Id: 2.
Expected: 403 Forbidden.
Actual: 200 OK. Alice's items are bought and the product stock goes down.

The other operations (view, add item, remove item) already return 403 for
a cart that belongs to someone else. Only checkout is unprotected.

ROOT CAUSE
----------
Missing authorization check.

File: src/main/java/com/shopcart/service/CartService.java
Method: checkout

getCart, addItem and removeItem all call checkOwner(cart, userId) right
after loading the cart. checkout loads the cart but never calls it, so it
never asks whether the user is allowed to use that cart.

AUTHENTICATION VS AUTHORIZATION
-------------------------------
- Authentication: "Who are you?"
- Authorization: "Are you allowed to do this?"

This bug is about authorization. The app already knows Bob is user 2
(from the X-User-Id header). It forgot to check whether Bob is allowed to
use cart 1.

In this project the X-User-Id header stands in for a real login. A real
app would get the user id from a login token (for example a JWT) and not
from a header the caller can set freely.

HOW THE EXISTING CHECK WORKS
----------------------------
The service already has this method:

    private void checkOwner(Cart cart, Long userId) {
        if (!cart.getOwner().getId().equals(userId)) {
            throw new UnauthorizedException("You do not own this cart");
        }
    }

- If the cart's owner id equals the user id, nothing happens.
- If they differ, UnauthorizedException is thrown.
- GlobalExceptionHandler maps UnauthorizedException to 403 Forbidden with
  the body {"error": "You do not own this cart"}.

THE FIX
-------
In checkout, call checkOwner right after the cart is loaded and BEFORE any
stock is changed:

    public CheckoutResponse checkout(Long cartId, Long userId) {
        Cart cart = cartRepository.findByIdWithItems(cartId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Cart not found: " + cartId));

        checkOwner(cart, userId);        // added line

        ... rest of checkout ...
    }

WHY THE ORDER MATTERS
---------------------
The check must come before the loop that reduces stock. Refuse the
request first, then do the work. Doing the work first and failing later
relies on a rollback to undo it, which is riskier and wasteful.

CONCEPTS USED
-------------
1. Authorization check on every operation
   Every operation that touches a user's data must verify ownership. One
   forgotten method leaves a hole, even if all the others are protected.

2. Reuse existing code
   The check already existed. The bug was a missing call, not missing
   logic.

3. Fail fast
   Validate permissions and inputs first. Change data only after all
   checks pass.

4. HTTP status codes
   - 401 Unauthorized: not logged in or identity unknown.
   - 403 Forbidden: identity is known but not allowed.
   - 404 Not Found: the resource does not exist.

5. Exception to HTTP mapping
   Services throw exceptions. GlobalExceptionHandler (@RestControllerAdvice)
   converts each exception type into an HTTP status and response body.

HOW TO RECOGNIZE THIS TYPE OF BUG
---------------------------------
- Compare sibling methods side by side. If four methods call a check and
  one does not, that one is the suspect.
- Test every operation with a different user than the owner.
- When user A can read or change user B's data by changing an id in the
  URL, it is called an IDOR (Insecure Direct Object Reference) bug. It is
  one of the most common security bugs in real applications.

HOW TO VERIFY
-------------
Restart the app so the data is clean.

1. Alice (X-User-Id: 1) adds 1 Mouse (productId 2) to cart 1.
2. Bob (X-User-Id: 2) calls POST /api/carts/1/checkout.
   Expected: 403 with {"error":"You do not own this cart"}.
3. Check products in the H2 console: Mouse stock is still 100.
4. Alice calls POST /api/carts/1/checkout on her own cart.
   Expected: 200 with total 25.50 and units 1. Mouse stock becomes 99.

Step 4 proves the real owner is not blocked.

KEY TAKEAWAYS
-------------
- A missing check can be as harmful as a wrong check.
- Always test with the wrong user, not only the right one.
- Do permission checks first, before changing any data.
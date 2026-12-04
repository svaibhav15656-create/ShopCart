basically there are two types of storage which are permanent and temp so something is removed from temp then after reloading i will come again we need to remove thatf rom permanenet db also this is done by adding orphanRemoval = true in @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL)
it will become like this @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true)

it will tell this is done now remove the actucal row from permanent db also


how to recognise to add this 
Sign	Example here
The API says success (200) but nothing really changed	Checkout returns 200 and the cart is still full
The change is gone or undone next time you look	The removed item comes back
The code removes something from a list but never calls a delete	clear() or removeIf() on getItems()
The data is in a parent-child relationship	A cart has items, an order has lines
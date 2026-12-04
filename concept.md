basically there are two types of storage which are permanent and temp so something is removed from temp then after reloading i will come again we need to remove thatf rom permanenet db also this is done by adding orphanRemoval = true in @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL)
it will become like this @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true)

it will tell this is done now remove the actucal row from permanent db also

By default, Lite Config copies state field by field, sharing immutable values and rebuilding lists,
maps, arrays and nested objects. `@Ignore` fields keep their value by reference. Types with a custom
codec are copied through their JSON form.

That works for every model, but a hand-written `StateCloner` can still be faster for very large or
frequently copied configs.

```java
public final class MyModConfigCloner implements StateCloner<MyModConfig> {

    @Override
    public MyModConfig copy(MyModConfig source) {
        MyModConfig copy = new MyModConfig();
        copy.hudScale = source.hudScale;
        copy.showHints = source.showHints;
        copy.hiddenHints = new ArrayList<>(source.hiddenHints);
        return copy;
    }
}
```

Attach it on the config class:

```java
@Config(
    name = "mymod",
    stateCloner = MyModConfigCloner.class
)
public final class MyModConfig {
    public int hudScale;
}
```

## When to use a custom cloner

Use one when:

- `copy()` is on a hot path.
- The default copy is correct but more expensive than you need.
- You want full control over how mutable children are duplicated.

## Rules for a cloner

A custom `StateCloner` must:

- Return a fully independent copy.
- Preserve every persisted field correctly.
- Support concurrent copies of the config from any caller thread.
- Work before Minecraft instances, worlds, connections, or executors exist.

Deep-copy mutable nested state such as lists, maps, and child objects. Immutable values can be
reused.

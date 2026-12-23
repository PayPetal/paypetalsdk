"""Base class for API objects: snake_case attributes over the original JSON, unknown fields kept."""

from __future__ import annotations

import re
import types
import typing
from collections.abc import Iterator, Mapping
from typing import Any, ClassVar, Union, get_args, get_origin

_CAMEL = re.compile(r"_([a-z0-9])")


def to_camel(name: str) -> str:
    return _CAMEL.sub(lambda m: m.group(1).upper(), name)


def to_snake(name: str) -> str:
    return re.sub(r"(?<!^)(?=[A-Z])", "_", name).lower()


def _converter(hint: Any) -> Any:
    """Returns a function converting raw JSON to the hinted object type, or None if no conversion applies."""
    origin = get_origin(hint)
    if origin in (Union, types.UnionType):
        convs = [c for c in (_converter(a) for a in get_args(hint)) if c is not None]
        if not convs:
            return None
        first = convs[0]
        return lambda v: first(v) if isinstance(v, (dict, list)) else v
    if origin is list:
        (item,) = get_args(hint) or (Any,)
        inner = _converter(item)
        if inner is None:
            return None
        return lambda v: [inner(x) for x in v] if isinstance(v, list) else v  # pyright: ignore[reportUnknownVariableType]
    if isinstance(hint, type) and issubclass(hint, PayPetalObject):
        cls: type[PayPetalObject] = hint
        return lambda v: cls(v) if isinstance(v, dict) else v  # pyright: ignore[reportUnknownArgumentType]
    return None


class PayPetalObject(Mapping[str, Any]):
    """An object returned by the API.

    - Attributes use snake_case (``payout.total_debit``); item access uses the API's own keys
      (``payout["totalDebit"]``).
    - Money values are :class:`decimal.Decimal`.
    - Fields the SDK does not know yet are kept and reachable both ways.
    """

    _converters: ClassVar[dict[str, Any] | None] = None

    def __init__(self, data: Mapping[str, Any] | None = None) -> None:
        raw: dict[str, Any] = dict(data or {})
        convs = type(self)._field_converters()
        for camel, conv in convs.items():
            if camel in raw and raw[camel] is not None:
                raw[camel] = conv(raw[camel])
        object.__setattr__(self, "_data", raw)

    @classmethod
    def _field_converters(cls) -> dict[str, Any]:
        if cls.__dict__.get("_converters") is None:
            out: dict[str, Any] = {}
            hints = typing.get_type_hints(cls)
            for name, hint in hints.items():
                if name.startswith("_") or get_origin(hint) is ClassVar:
                    continue
                conv = _converter(hint)
                if conv is not None:
                    out[to_camel(name)] = conv
            cls._converters = out
        return cls._converters or {}

    # -- attribute access
    def __getattr__(self, name: str) -> Any:
        if name.startswith("__"):
            raise AttributeError(name)
        data: dict[str, Any] = object.__getattribute__(self, "_data")
        camel = to_camel(name)
        if camel in data:
            return data[camel]
        if name in data:
            return data[name]
        if name in typing.get_type_hints(type(self)):
            return None
        raise AttributeError(f"{type(self).__name__} has no field {name!r}")

    def __setattr__(self, name: str, value: Any) -> None:
        raise AttributeError(f"{type(self).__name__} is read-only")

    # -- mapping access (API keys)
    def __getitem__(self, key: str) -> Any:
        return self._data[key]

    def __iter__(self) -> Iterator[str]:
        return iter(self._data)

    def __len__(self) -> int:
        return len(self._data)

    def __eq__(self, other: object) -> bool:
        if isinstance(other, PayPetalObject):
            return self._data == other._data
        if isinstance(other, Mapping):
            return self.to_dict() == dict(other)  # pyright: ignore[reportUnknownArgumentType]
        return NotImplemented

    __hash__ = None  # type: ignore[assignment]

    def to_dict(self) -> dict[str, Any]:
        """The object as plain JSON-like data with the API's keys (money stays Decimal)."""

        def plain(v: Any) -> Any:
            if isinstance(v, PayPetalObject):
                return v.to_dict()
            if isinstance(v, list):
                return [plain(x) for x in v]  # pyright: ignore[reportUnknownVariableType]
            return v

        return {k: plain(v) for k, v in self._data.items()}

    def __repr__(self) -> str:
        return f"{type(self).__name__}({self.to_dict()!r})"

    if typing.TYPE_CHECKING:
        _data: dict[str, Any]

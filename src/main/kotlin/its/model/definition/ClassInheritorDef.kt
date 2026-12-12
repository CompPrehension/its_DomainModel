package its.model.definition

/**
 * Общий класс для классов и объектов - реализация наследования от классов
 */
sealed class ClassInheritorDef<Self : ClassInheritorDef<Self>> : DomainDefWithMeta<Self>() {

    protected abstract val parentClassName: String?
    abstract val definedPropertyValues: PropertyValueStatements<Self>

    // Снимок наследуемых данных для быстрых runtime-запросов; накопительная валидация ниже остается без кэша.
    private data class InheritedDataIndex(
        val version: Long,
        // Цепочка классов от ближайшего класса к более общим родителям.
        val lineage: List<ClassDef>,
        // Индекс имен классов из lineage для быстрых проверок наследования по имени.
        val lineageByName: Set<String>,
        // Индекс классов из lineage для быстрых проверок наследования по объекту ClassDef.
        val lineageSet: Set<ClassDef>,
        // Список всех доступных свойств в порядке прежнего обхода lineage.
        val allProperties: List<PropertyDef>,
        // Список всех доступных отношений в порядке прежнего обхода lineage.
        val allRelationships: List<RelationshipDef>,
        // Индекс первого доступного свойства по имени.
        val propertyByName: Map<String, PropertyDef>,
        // Индекс первого доступного отношения по имени.
        val relationshipByName: Map<String, RelationshipDef>,
    )

    @Volatile
    private var inheritedDataCache: InheritedDataIndex? = null
    private val inheritedDataCacheLock = Any()

    private fun inheritedData(): InheritedDataIndex {
        val version = domainModel.definitionVersion
        val cached = inheritedDataCache
        if (cached != null && cached.version == version) return cached

        return synchronized(inheritedDataCacheLock) {
            val lockedCached = inheritedDataCache
            if (lockedCached != null && lockedCached.version == version) lockedCached else buildInheritedData(version).also {
                inheritedDataCache = it
            }
        }
    }

    private fun buildInheritedData(version: Long): InheritedDataIndex {
        // У экземпляра нет собственных объявлений. Вся цепочка и её индексы принадлежат классу.
        if (this is ObjectDef) {
            val owner: ClassInheritorDef<*> = clazz
            return owner.inheritedData()
        }
        val lineage = getKnownInheritanceLineage(DomainValidationResultsThrowImmediately())

        val allProperties = ArrayList<PropertyDef>(lineage.sumOf { it.declaredProperties.size })
        val propertyByName = linkedMapOf<String, PropertyDef>()
        for (clazz in lineage) {
            for (property in clazz.declaredProperties) {
                allProperties.add(property)
                // Первый найденный элемент ближе к текущему классу и повторяет прежнюю логику поиска по lineage.
                propertyByName.putIfAbsent(property.name, property)
            }
        }

        val allRelationships = ArrayList<RelationshipDef>(lineage.sumOf { it.declaredRelationships.size })
        val relationshipByName = linkedMapOf<String, RelationshipDef>()
        for (clazz in lineage) {
            for (relationship in clazz.declaredRelationships) {
                allRelationships.add(relationship)
                // Первый найденный элемент ближе к текущему классу и повторяет прежнюю логику поиска по lineage.
                relationshipByName.putIfAbsent(relationship.name, relationship)
            }
        }

        return InheritedDataIndex(
            version,
            lineage,
            lineage.mapTo(HashSet(lineage.size)) { it.name },
            lineage.toHashSet(),
            allProperties,
            allRelationships,
            propertyByName,
            relationshipByName,
        )
    }

    /**
     * Для валидации - получить класс-родитель,
     * или добавить сообщение о его неизвестности в [results]
     */
    internal fun getKnownParentClass(results: DomainValidationResults): ClassDef? =
        resolveParentClass(results::unknown)

    private inline fun resolveParentClass(onUnknown: (String) -> Unit): ClassDef? {
        val parent = parentClassName ?: return null
        val clazz = domainModel.classes.get(parent)
        if (clazz == null) {
            onUnknown("No class definition '$parent' found to be defined as $name's parent class")
        }
        return clazz
    }

    /**
     * Для валидации - получить известную цепочку классов-родителей
     * (включая данный класс, если этот метод вызывается для класса)
     * добавляя сообщение о неизвестных родителях в [results], если такие есть
     */
    internal fun getKnownInheritanceLineage(results: DomainValidationResults): List<ClassDef> {
        val lineage = ArrayList<ClassDef>(4)
        var p = if (this is ClassDef) this else getKnownParentClass(results)
        while (p != null) {
            lineage.add(p)
            p = p.getKnownParentClass(results)
            if (p === this) {
                results.invalid("$description is a supertype of itself (lineage is ${lineage.map { it.name }})")
                break
            }
        }
        return lineage
    }

    /**
     * Валидация - найти определение свойства по имени; любые ошибки кладутся в [results]
     */
    internal fun findPropertyDef(propertyName: String, results: DomainValidationResults): PropertyDef? {
        if (results is DomainValidationResultsThrowImmediately) {
            // Быстрый путь только для операций на валидном домене; обычная валидация должна накопить все ошибки.
            return findPropertyDef(propertyName)
        }
        for (clazz in getKnownInheritanceLineage(results)) {
            val found = clazz.declaredProperties.get(propertyName)
            if (found != null) return found
        }
        return null
    }

    /**
     * Валидация - найти определение отношения по имени; любые ошибки кладутся в [results]
     */
    internal fun findRelationshipDef(
        relationshipName: String,
        results: DomainValidationResults
    ): RelationshipDef? {
        if (results is DomainValidationResultsThrowImmediately) {
            // Быстрый путь только для операций на валидном домене; обычная валидация должна накопить все ошибки.
            return findRelationshipDef(relationshipName)
        }
        for (clazz in getKnownInheritanceLineage(results)) {
            val found = clazz.declaredRelationships.get(relationshipName)
            if (found != null) return found
        }
        return null
    }

    //---Операции (на валидном домене)---

    /**
     * Родительcкий класс данной сущности
     *
     * *(Для объектов данное свойство всегда присутствует (не null) - используй [ObjectDef.clazz])*
     */
    val parentClass: ClassDef?
        get() = resolveParentClass(::unknown)

    /**
     * Получить цепочку классов объекта
     */
    fun getInheritanceLineage() = inheritedData().lineage.toMutableList()

    /**
     * Наследуется ли от класса
     */
    fun inheritsFrom(className: String) = className in inheritedData().lineageByName

    /**
     * Наследуется ли от класса
     */
    fun inheritsFrom(classDef: ClassDef) = classDef in inheritedData().lineageSet

    /**
     * Все определенные для данной сущности свойства
     */
    val allProperties: List<PropertyDef>
        get() {
            return inheritedData().allProperties.toMutableList()
        }

    /**
     * Найти определение свойства по имени, с учетом наследования
     */
    fun findPropertyDef(propertyName: String) = inheritedData().propertyByName[propertyName]

    /**
     * Все определенные для данной сущности отношения
     */
    val allRelationships: List<RelationshipDef>
        get() {
            return inheritedData().allRelationships.toMutableList()
        }

    /**
     * Найти определение отношения по имени, с учетом наследования
     */
    fun findRelationshipDef(relationshipName: String) = inheritedData().relationshipByName[relationshipName]

    /**
     * Получить значение свойства с учетом наследования
     * @throws DomainNonConformityException если такого свойства не существует
     */
    fun getPropertyValue(propertyName: String, paramsValuesMap: Map<String, Any> = mapOf()): Any {
        if (findPropertyDef(propertyName) == null) {
            nonConforming("No property $propertyName exists for $description")
        }
        val defined = definedPropertyValues.get(propertyName, paramsValuesMap)
        if (defined != null) return defined.value
        for (clazz in inheritedData().lineage) {
            val found = clazz.definedPropertyValues.get(propertyName, paramsValuesMap)
            if (found != null) return found.value
        }
        nonConforming(
            "$description does not define a value for property '$propertyName'" +
                    if (paramsValuesMap.isEmpty()) "" else " and params ${NamedParamsValues(paramsValuesMap)}"
        )
    }
}

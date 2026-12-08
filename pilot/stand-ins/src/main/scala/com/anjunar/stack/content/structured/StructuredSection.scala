package com.anjunar.stack.content.structured

import com.anjunar.scalaee.json.mapper.annotation.JsonIgnore
import com.anjunar.stack.platform.persistence.AbstractEntity

/** Stand-in: the content of a section of a structured page; each feature describes its own. */
abstract class StructuredSectionContent extends AbstractEntity

/** Stand-in: a section of a structured page, a slot whose content a feature owns. */
class StructuredSection(var kind: String = "") extends AbstractEntity:
  @JsonIgnore var content: Option[StructuredSectionContent] = None
